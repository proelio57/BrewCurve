package com.brewlog.app.domain

/**
 * Notices when steaming is done, from the boiler's pressure and temperature: both fall while the steam valve is open
 * and rise again once it is closed. Pure (no timers, no I/O); feed it about once a second while the machine is in
 * steam mode. Twin of SteamWatch.swift, with the same numbers.
 */
class SteamWatch {
    private class Reading(val time: Long, val pressure: Double, val temperature: Double)

    private class Steaming(
        val start: Long,
        val highPressure: Double,
        val highTemperature: Double,
        var lowPressure: Double,
        var lowTemperature: Double,
        var lowUntil: Long,
        var risingSince: Long? = null,
    )

    private val recent = mutableListOf<Reading>()
    private var steaming: Steaming? = null
    private var lastReading: Long? = null

    /** The steam valve is open. */
    val valveOpen: Boolean get() = steaming != null

    fun reset() {
        recent.clear()
        steaming = null
        lastReading = null
    }

    /** Returns true once when the valve was closed after steaming. */
    fun update(pressure: Double, temperature: Double, nowMs: Long): Boolean {
        lastReading?.let { if (nowMs - it > LONGEST_GAP_MS) reset() }
        lastReading = nowMs

        val current = steaming
        if (current == null) {
            if (temperature >= STEAM_TEMPERATURE) recent += Reading(nowMs, pressure, temperature)
            recent.removeAll { nowMs - it.time > WINDOW_MS }
            // The latest of the highest readings: the moment before the valve opened.
            val top = recent.reduceOrNull { best, next -> if (next.pressure >= best.pressure) next else best } ?: return false
            if (top.pressure - pressure < PRESSURE_DROP) return false
            steaming = Steaming(top.time, top.pressure, recent.maxOf { it.temperature }, pressure, temperature, lowUntil = nowMs)
            return false
        }

        current.lowPressure = minOf(current.lowPressure, pressure)
        current.lowTemperature = minOf(current.lowTemperature, temperature)
        if (pressure <= current.lowPressure + LOW_BAND) current.lowUntil = nowMs

        val rise = maxOf(PRESSURE_RISE, PRESSURE_RISE_SHARE * (current.highPressure - current.lowPressure))
        if (pressure >= current.lowPressure + rise) {
            val since = current.risingSince ?: nowMs.also { current.risingSince = it }
            if (nowMs - since >= SETTLE_MS) {
                if (current.lowUntil - current.start < SHORTEST_MS) {
                    reset()
                    return false
                }
                if (current.highTemperature - current.lowTemperature >= TEMPERATURE_DROP &&
                    temperature >= current.lowTemperature + TEMPERATURE_RISE
                ) {
                    reset()
                    return true
                }
            }
        } else {
            current.risingSince = null
        }
        if (nowMs - current.start > LONGEST_MS) reset()
        return false
    }

    companion object {
        /**
         * Below this the boiler has no steam yet. After a shot the leftover pressure falls and then builds up again
         * while the boiler heats, which would look just like steaming.
         */
        const val STEAM_TEMPERATURE = 115.0
        /**
         * The valve is open when the pressure falls this much (bar) within [WINDOW_MS]. A closed boiler that overshot
         * its target cools down far slower.
         */
        const val PRESSURE_DROP = 0.5
        const val WINDOW_MS = 20_000L
        /** The boiler also has to lose this much (°C) while the valve is open, and get some of it back afterwards. */
        const val TEMPERATURE_DROP = 1.0
        const val TEMPERATURE_RISE = 0.3
        /** Shorter is clearing the wand, not steaming milk. */
        const val SHORTEST_MS = 10_000L
        /** The valve is closed when the pressure is back up by this much (bar), and by this share of what it lost… */
        const val PRESSURE_RISE = 0.4
        const val PRESSURE_RISE_SHARE = 0.3
        /** …for this long. */
        const val SETTLE_MS = 5_000L
        /** Within this much (bar) of the lowest pressure the valve still counts as open. */
        const val LOW_BAND = 0.2
        /** After this long without a reading (or without an end) it starts over. */
        const val LONGEST_GAP_MS = 5_000L
        const val LONGEST_MS = 600_000L
    }
}

/**
 * What follows after steaming: the steam part of PowerRules.swift. Android has no smart plug and no auto-off, so the
 * rest of it has no twin here. Modes are GaggiMate's (0 standby, 1 brew, 2 steam); null while not connected.
 */
class SteamRules {
    enum class Action {
        /** Back from steam to brew after a milk drink: ask once whether to switch off. */
        ASK_SWITCH_OFF,
        /** The steam valve was closed after steaming ([SteamWatch]): switch off or ask, see [AfterSteaming]. */
        STEAMED,
    }

    private val watch = SteamWatch()
    private var followUp = false
    private var lastMode: Int? = null

    /** BrewCurve switched to steam after a shot. */
    fun steamChosen() { followUp = true }

    fun switchedOff() { followUp = false }

    fun update(mode: Int?, pressure: Double?, temperature: Double?, nowMs: Long): Action? {
        var action: Action? = null
        val changed = mode != null && mode != lastMode
        if (changed && lastMode == STEAM && mode == BREW && followUp) {
            followUp = false
            action = Action.ASK_SWITCH_OFF
        }
        if (changed && mode == STANDBY) followUp = false
        if (mode == STEAM && pressure != null && temperature != null) {
            if (watch.update(pressure, temperature, nowMs)) {
                // Answered now: going back to brew afterwards doesn't ask again.
                followUp = false
                action = Action.STEAMED
            }
        } else {
            watch.reset()
        }
        if (mode != null) lastMode = mode
        return action
    }

    private companion object {
        const val STANDBY = 0
        const val BREW = 1
        const val STEAM = 2
    }
}
