package com.brewlog.app.brewing

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.brewlog.app.AppContainer
import com.brewlog.app.BrewConfig
import com.brewlog.app.MilkWeighing
import com.brewlog.app.domain.AfterShot
import com.brewlog.app.domain.Brew
import com.brewlog.app.domain.InputLimits
import com.brewlog.app.domain.MilkTiming
import com.brewlog.app.domain.grams
import com.brewlog.app.domain.tr
import com.brewlog.app.scale.monotonicMillis
import com.brewlog.app.ui.screens.brewerLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The brew from "Start brew" until it is saved or discarded. It feeds the [session] (scale, pressure, machine, clock)
 * and saves the result without needing the screen: [BrewService] keeps the app running while you look elsewhere.
 */
class LiveBrew(config: BrewConfig, val session: BrewSession, private val container: AppContainer, private val context: Context) {
    /** Dose, grind, temperature and yield can still be changed until the pour. */
    var config by mutableStateOf(config)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var detach: () -> Unit = {}
    /** Without it the processor sleeps with the screen off, and the step cues with it. */
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "brewcurve:brew").apply { setReferenceCounted(false) }

    private val forgotten = ForgottenStart()

    /** Milk drink with "Weigh the milk: Before the shot". Not for one switched on later, whose milk is weighed after it. */
    private val milkFirst = session.isEspresso && session.recipe.isMilkDrink && container.settings.current.milkTiming == MilkTiming.BEFORE
    /** The milk step comes first; the session starts when it is done, because both use the scale. */
    var weighingMilk by mutableStateOf(milkFirst)
        private set
    private var milkBefore: Double? = null

    /** The milk step before the shot is done, or skipped with null. */
    fun milkWeighed(grams: Double?) {
        if (!weighingMilk) return
        milkBefore = grams
        weighingMilk = false
        startSession()
    }

    private fun startSession() {
        detach = session.attach()
        session.prepare()
    }

    /** Discards a brew nobody came back to start. Also asked before each reading: a cup put on much later must not start it. */
    private fun endIfForgotten(): Boolean {
        val weight = if (weighingMilk) container.scale.weight.value else session.state.value.weight
        val over = forgotten.isOver(monotonicMillis(), container.inFront, session.phase, weight)
        if (over) discard()
        return over
    }

    fun start() {
        session.onAutoFinish = { finish() }
        scope.launch { container.scale.readings.collect { if (!endIfForgotten() && !weighingMilk) session.ingest(it.grams, it.timeMillis) } }
        // BOOKOO Espresso Monitor: rising pressure starts the shot timer, the readings make the pressure curve.
        scope.launch {
            container.pressure.ready.collectLatest { ready ->
                if (ready) container.pressure.readings.collect { if (!weighingMilk) session.monitorReading(it.bar, it.timeMillis) }
            }
        }
        if (!weighingMilk) startSession()
        scope.launch {
            while (isActive && !endIfForgotten()) {
                if (!weighingMilk) session.tick()
                keepAwake(session.phase == BrewPhase.BREWING)
                delay(50)
            }
        }
        // The notification follows the scale and the step about once a second, and a new step right away.
        scope.launch {
            var shown: NotificationContent? = null
            while (isActive) {
                val content = notificationContent()
                if (content != shown) BrewNotificationManager.show(context, content, notificationClock)
                shown = content
                val left = countdown?.let { (it.remaining * 1000).toLong() + 50 } ?: 1_000
                delay(left.coerceAtMost(1_000))
            }
        }
        BrewService.start(context)
    }

    private val countdown: StepCountdown? get() = stepCountdown(session.recipe, session.state.value)

    /** Down to the next step, or the brew time when nothing comes next. */
    val notificationClock: NotificationClock?
        get() = countdown?.let { NotificationClock(it.remaining, countsDown = true) }
            ?: session.elapsed.takeIf { session.phase == BrewPhase.BREWING }?.let { NotificationClock(it, countsDown = false) }

    fun notificationContent(): NotificationContent {
        val milk = session.recipe.milk
        if (weighingMilk && milk != null) return NotificationContent(session.recipe.name, "${tr("Weigh the milk")} · ${milk.grams()}", timer = false)
        val snapshot = session.state.value
        val scaleReady = if (snapshot.phase.isPreparing) container.scale.isReady else snapshot.usesScale
        val title = prepareTitle(snapshot.phase, session.isEspresso, session.followsMachine, scaleReady)
        return NotificationContent(session.recipe.name,
            notificationText(session.recipe, snapshot, title, config.brewerLabel, session.plannedDose), snapshot.phase == BrewPhase.BREWING,
            progress = stepCountdown(session.recipe, snapshot)?.let { (it.length - it.remaining).toInt() to it.length.toInt() })
    }

    /** Started by accident: back to Ready, with the dose, the recipe and the gear as they were. */
    fun undoStart() {
        if (container.pressure.isReady) container.pressure.brewFinished()
        session.undoStart()
        container.voice.stop()
    }

    fun discard() {
        if (container.pressure.isReady) container.pressure.brewFinished()
        session.discard()
        container.voice.stop()
        end(savedAs = null)
    }

    /** [heldFor]: see [BrewSession.finish]. */
    fun finish(heldFor: Double = 0.0) {
        if (session.phase != BrewPhase.BREWING) return
        if (container.pressure.isReady) container.pressure.brewFinished()
        session.finish(heldFor)
        val config = config
        val brew = Brew(
            recipeId = session.recipe.id,
            recipeName = session.recipe.name,
            recipe = session.judgedRecipe,
            dose = session.dose,
            targetWater = session.recipe.water,
            finalWeight = session.finalWeight,
            totalTime = session.elapsed,
            waterTemp = if (session.isEspresso) session.shotTemperature(planned = config.waterTemp) else config.waterTemp,
            grindSetting = config.grindText,
            grindValue = config.grindValue,
            brewerId = config.brewer?.id,
            brewerName = config.brewer?.name ?: "",
            grinderId = config.grinder?.id,
            grinderName = config.grinder?.name ?: "",
            grinderSpec = config.grinder?.grinder,
            filterId = config.filter?.id,
            filterName = config.filter?.name ?: "",
            filterFlow = config.filter?.filterFlow,
            filterIdealRoast = config.filter?.idealRoast,
            beanId = config.beanId,
            usedScale = session.usesScale,
            waterId = config.water?.id,
            waterName = config.water?.name ?: "",
            milkWeight = milkBefore.takeIf { session.recipe.isMilkDrink },
        )
        container.repository.saveNewBrew(brew, if (session.usesScale) session.recordedSamples() else emptyList(), session.recordedMachineSamples())
        container.syncAfterBrew()
        ReviewReminder.schedule(context, brew.id, brew.recipeName, container.settings.current.reviewReminderMinutes)
        if (session.isEspresso) afterShot(brew.id)
        end(savedAs = brew.id)
    }

    /**
     * A milk drink switches to steam and weighs the milk; an espresso asks about switching off, or switches off
     * (Settings → After an espresso).
     */
    private fun afterShot(brewId: String) {
        val power = container.power
        val action = AfterShot.action(session.recipe.isMilkDrink, container.machine.canSwitchToSteam, container.machine.canSwitchOff,
            container.settings.current.steamAfterShot, if (milkFirst) MilkTiming.BEFORE else MilkTiming.AFTER)
        when (action) {
            AfterShot.STEAM, AfterShot.STEAM_AND_MILK -> power.steamForMilk()
            AfterShot.ASK_SWITCH_OFF -> power.askAfterShot = true
            AfterShot.SWITCH_OFF -> power.switchOff()
            AfterShot.MILK, AfterShot.NOTHING -> Unit
        }
        val milk = session.recipe.milk
        if (milk != null && (action == AfterShot.STEAM_AND_MILK || action == AfterShot.MILK)) {
            container.milkWeighing = MilkWeighing(brewId, milk, steaming = action == AfterShot.STEAM_AND_MILK)
        }
    }

    private fun end(savedAs: String?) {
        scope.cancel()
        detach()
        keepAwake(false)
        container.brewEnded(savedAs)
        BrewService.refresh(context, container)
    }

    private fun keepAwake(on: Boolean) {
        if (on == wakeLock.isHeld) return
        if (on) wakeLock.acquire((InputLimits.MAX_BREW_SECONDS * 1000).toLong() + 60_000) else wakeLock.release()
    }
}
