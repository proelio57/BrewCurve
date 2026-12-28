package com.brewlog.app.domain

// Milk drinks: twin of MilkStep, MilkTiming, SteamAfterShot and AfterShot in Swift. Same rules, same tests.

/** Values for the milk step of a milk drink ([Recipe.milk]). */
object MilkStep {
    /** Milk when "Milk drink" is switched on for a recipe without a milk amount. */
    const val DEFAULT_MILK = 150.0

    /** The scale counts as at the target from this close below it. */
    const val REACHED_WITHIN = 2.0

    /** 0…1 towards the target, for the pitcher. */
    fun progress(weight: Double, target: Double): Double = if (target > 0) (weight / target).coerceIn(0.0, 1.0) else 0.0

    /** The weight to keep: nothing (null) below 1 g, so skipping or never pouring leaves no milk on the brew. */
    fun recorded(weight: Double): Double? = if (weight >= 1) roundHalfAway(weight * 10) / 10 else null
}

/** Settings → After the shot → Weigh the milk: when the milk of a milk drink is weighed. */
enum class MilkTiming(val raw: String, private val shown: () -> String) {
    /** After the shot, while the machine heats up for steam. */
    AFTER("after", { tr("After the shot") }),
    /** Before the shot: pitcher on the scale first, then the shot. */
    BEFORE("before", { tr("Before the shot") });

    val title: String get() = shown()
}

/**
 * Settings → After an espresso: what happens after a shot without milk. A milk drink always switches the machine to
 * steam. (Stored under the old key; the old "steam" value reads as [ASK].)
 */
enum class SteamAfterShot(val raw: String, private val shown: () -> String) {
    ASK("ask", { tr("Ask to switch off") }),
    /** Put the machine into standby. */
    SWITCH_OFF("switchOff", { tr("Switch off") }),
    OFF("off", { tr("Nothing") });

    val title: String get() = shown()

    companion object {
        fun from(raw: String?): SteamAfterShot = entries.firstOrNull { it.raw == raw } ?: ASK
    }
}

/** What BrewCurve does with the machine when a shot is done. */
enum class AfterShot {
    /** Milk drink: switch to steam and weigh the milk. */
    STEAM_AND_MILK,
    /** Milk drink whose milk was weighed before the shot: only switch to steam. */
    STEAM,
    /** Milk drink on a machine BrewCurve can't switch: only weigh the milk. */
    MILK,
    ASK_SWITCH_OFF,
    SWITCH_OFF,
    NOTHING;

    companion object {
        fun action(milkDrink: Boolean, canSteam: Boolean, canSwitchOff: Boolean, setting: SteamAfterShot,
                   milkTiming: MilkTiming = MilkTiming.AFTER): AfterShot = when {
            milkDrink && milkTiming == MilkTiming.BEFORE -> if (canSteam) STEAM else NOTHING
            milkDrink -> if (canSteam) STEAM_AND_MILK else MILK
            !canSwitchOff -> NOTHING
            else -> when (setting) {
                SteamAfterShot.ASK -> ASK_SWITCH_OFF
                SteamAfterShot.SWITCH_OFF -> SWITCH_OFF
                SteamAfterShot.OFF -> NOTHING
            }
        }
    }
}
