package com.brewlog.app.domain

/** What BrewCurve does when steaming is done (Settings → After the shot → After steaming). Twin of AfterSteaming.swift. */
enum class AfterSteaming(val raw: String, private val shown: () -> String) {
    /** Ask; after [ANSWERS_TO_LEARN] times "Switch off" in a row it becomes [SWITCH_OFF]. */
    ASK("ask", { tr("Ask") }),
    SWITCH_OFF("switchOff", { tr("Switch off") }),
    LEAVE_ON("leaveOn", { tr("Leave it on") });

    val title: String get() = shown()

    companion object {
        const val ANSWERS_TO_LEARN = 2

        fun from(raw: String?): AfterSteaming = entries.firstOrNull { it.raw == raw } ?: ASK

        /** The next "Switch off" makes it the rule. */
        fun learnsNext(settings: AppSettings): Boolean =
            settings.afterSteaming == ASK && settings.steamAnswers + 1 >= ANSWERS_TO_LEARN

        /** The settings after an answer to "Done steaming?". "Not now" starts the count again. */
        fun answered(settings: AppSettings, switchOff: Boolean): AppSettings = when {
            settings.afterSteaming != ASK -> settings
            !switchOff -> settings.copy(steamAnswers = 0)
            learnsNext(settings) -> settings.copy(afterSteaming = SWITCH_OFF, steamAnswers = 0)
            else -> settings.copy(steamAnswers = settings.steamAnswers + 1)
        }
    }
}
