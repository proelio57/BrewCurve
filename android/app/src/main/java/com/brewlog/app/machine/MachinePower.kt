package com.brewlog.app.machine

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brewlog.app.data.SettingsRepository
import com.brewlog.app.domain.AfterSteaming
import com.brewlog.app.domain.SteamRules
import com.brewlog.app.domain.tr
import com.brewlog.app.scale.monotonicMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Switches the espresso machine off (standby) after a shot or after steaming. The steam part of MachinePower.swift;
 * the decisions are in [SteamRules] and [AfterSteaming].
 *
 * While the machine is in steam mode the app keeps running for up to [STEAM_AWAKE_MS], also with the phone locked, to
 * notice when steaming is done: [watching] keeps BrewService going.
 */
class MachinePower(
    private val context: Context,
    private val machine: MachineManager,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val inFront: () -> Boolean,
    /** [watching] changed: start or stop the service. */
    private val onWatching: () -> Unit,
    private val haptic: () -> Unit,
) {
    /** Steaming is done: ask once whether to switch off. */
    var askSwitchOff by mutableStateOf(false)
        private set
    /** An espresso is done (Settings → After an espresso: ask). */
    var askAfterShot by mutableStateOf(false)

    /** Keep the app running to notice the end of steaming. */
    var watching = false
        private set

    private val rules = SteamRules()
    /** When the machine went to steam mode; null in any other mode. */
    private var steamSince: Long? = null
    private var watchEnd: Job? = null
    private var switchingOff: Job? = null
    /** Without it the processor sleeps with the screen off. */
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "brewcurve:steam").apply { setReferenceCounted(false) }

    /** The machine's mode, null while unknown or for a machine BrewCurve can't switch. */
    private fun mode(state: MachineState): Int? =
        if (state.isConnected && (state.kind == MachineKind.GAGGIMATE || state.kind == MachineKind.DEMO)) state.status.mode else null

    fun start() {
        scope.launch {
            machine.state.map { it.kind to mode(it) }.distinctUntilChanged().collectLatest { (kind, mode) ->
                followMode(mode, switchable = kind == MachineKind.GAGGIMATE || kind == MachineKind.DEMO)
                // Once a second in steam mode only: nothing else needs watching.
                do {
                    check()
                    delay(1_000)
                } while (mode == MachineMode.STEAM.value)
            }
        }
    }

    private fun check() {
        val state = machine.state.value
        val status = state.status
        val pressure = status.pressure.takeIf { status.hasPressure != false }
        when (rules.update(mode(state), pressure, status.temperature, monotonicMillis())) {
            // Back to brew by hand, maybe for another shot: never switched off without asking.
            SteamRules.Action.ASK_SWITCH_OFF -> if (settings.current.afterSteaming != AfterSteaming.LEAVE_ON) ask()
            SteamRules.Action.STEAMED -> when (settings.current.afterSteaming) {
                AfterSteaming.ASK -> ask()
                AfterSteaming.SWITCH_OFF -> switchOff()
                AfterSteaming.LEAVE_ON -> Unit
            }
            null -> Unit
        }
    }

    private fun followMode(mode: Int?, switchable: Boolean) {
        // It went off some other way: nothing left to ask.
        if (mode == MachineMode.STANDBY.value) closeQuestion()
        when {
            mode == MachineMode.STEAM.value -> steamStarted()
            // A lost connection (null) may come back while still steaming.
            mode != null || !switchable -> steamEnded()
        }
    }

    /** Steam for the milk after a shot: ask about switching off once steaming is done. */
    fun steamForMilk() {
        switchingOff?.cancel()
        machine.setMode(MachineMode.STEAM)
        rules.steamChosen()
        // Not only when the machine reports it: until then the brew's service would have stopped.
        steamStarted()
    }

    private fun steamStarted() {
        if (steamSince != null) return
        steamSince = monotonicMillis()
        if (settings.current.afterSteaming == AfterSteaming.LEAVE_ON) return
        watching = true
        wakeLock.acquire(STEAM_AWAKE_MS)
        onWatching()
        watchEnd = scope.launch {
            delay(STEAM_REPORTED_MS)
            val mode = mode(machine.state.value)
            // The machine didn't take the steam mode.
            if (mode != null && mode != MachineMode.STEAM.value) return@launch steamEnded()
            delay(STEAM_AWAKE_MS - STEAM_REPORTED_MS)
            stopWatching()
        }
    }

    private fun steamEnded() {
        steamSince = null
        stopWatching()
    }

    private fun stopWatching() {
        if (!watching) return
        watching = false
        if (wakeLock.isHeld) wakeLock.release()
        onWatching()
        // Last: this may be running in it.
        watchEnd?.cancel()
        watchEnd = null
    }

    /** Standby, repeated until the machine reports it (30 s at most): after a pause the connection has to come back first. */
    fun switchOff(): Job {
        rules.switchedOff()
        switchingOff?.cancel()
        return scope.launch {
            withTimeoutOrNull(SWITCH_OFF_MS) {
                while (true) {
                    val mode = mode(machine.state.value)
                    if (mode == MachineMode.STANDBY.value) break
                    if (mode != null) {
                        machine.setMode(MachineMode.STANDBY)
                        delay(3_000)
                    }
                    delay(1_000)
                }
            }
        }.also { switchingOff = it }
    }

    // MARK: The question

    /** The text under "Done steaming?". */
    val question: String
        get() = if (AfterSteaming.learnsNext(settings.current)) {
            tr("Switch off this time too, and from then on the machine goes off by itself after steaming. Settings → After the shot changes that.")
        } else {
            tr("Puts the machine into standby.")
        }

    /** The question in the app or its notification was answered. */
    fun answer(switchOff: Boolean): Job? {
        closeQuestion()
        settings.update { AfterSteaming.answered(it, switchOff) }
        return if (switchOff) switchOff() else null
    }

    /** Closed without an answer. */
    fun closeQuestion() {
        askSwitchOff = false
        SteamNotice.cancel(context)
    }

    /** In the app a dialog asks; with the phone locked or in another app, a notification with the same two buttons. */
    private fun ask() {
        askSwitchOff = true
        if (inFront()) haptic() else SteamNotice.show(context, question)
    }

    companion object {
        /** How long the app stays awake in the background for steaming. */
        const val STEAM_AWAKE_MS = 15 * 60_000L
        private const val STEAM_REPORTED_MS = 10_000L
        private const val SWITCH_OFF_MS = 30_000L
    }
}
