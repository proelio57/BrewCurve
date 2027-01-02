package com.brewlog.app.brewing

import com.brewlog.app.domain.Recipe
import com.brewlog.app.domain.grams1
import com.brewlog.app.domain.num1
import com.brewlog.app.domain.tr

/** Before the timer runs: nothing to count yet, only something to do. */
val BrewPhase.isPreparing: Boolean
    get() = this == BrewPhase.RINSING || this == BrewPhase.DOSING || this == BrewPhase.PREPARING

/** What to do now, before the pour. */
fun prepareTitle(phase: BrewPhase, espresso: Boolean, followsMachine: Boolean, scaleReady: Boolean): String = when (phase) {
    BrewPhase.RINSING -> tr("Rinse the paper")
    BrewPhase.DOSING -> if (espresso) tr("Weigh the beans") else tr("Pour in the beans")
    BrewPhase.PREPARING -> when {
        espresso -> tr("Lock in the portafilter, cup on the scale")
        scaleReady -> tr("Put it on the scale")
        else -> tr("Add the coffee")
    }
    else -> when {
        espresso -> if (followsMachine) tr("Start the shot") else tr("Ready for the shot")
        scaleReady -> tr("Start pouring")
        else -> tr("Ready when you are")
    }
}

/** The current step in seconds, and what follows it. */
data class StepCountdown(val length: Double, val remaining: Double, val next: String)

/**
 * Until the next step, then until the target time, so you are back in time. Null when there is nothing to count down to,
 * and for a shot: its time is the result. Same as `countdown` of the iOS Live Activity.
 */
fun stepCountdown(recipe: Recipe, snapshot: BrewSnapshot): StepCountdown? {
    if (snapshot.phase != BrewPhase.BREWING || recipe.method.isEspresso) return null
    val start = snapshot.currentStepIndex?.let { recipe.steps.getOrNull(it) }?.time ?: 0.0
    val next = snapshot.nextStepIndex?.let { recipe.steps.getOrNull(it) }
    val end = next?.time ?: recipe.targetTime
    if (end <= start || end <= snapshot.elapsed) return null
    return StepCountdown(end - start, end - snapshot.elapsed, next?.headline ?: tr("Target time"))
}

/** The line in the notification: the step and the weight while brewing, before that what to do and with which brewer. */
fun notificationText(recipe: Recipe, snapshot: BrewSnapshot, title: String, brewer: String?, dose: Double): String {
    if (snapshot.phase == BrewPhase.BREWING) {
        val step = snapshot.currentStepIndex?.let { recipe.steps.getOrNull(it) }?.headline ?: tr("Brewing")
        val next = stepCountdown(recipe, snapshot)?.let { tr("Then: {step}", "step" to it.next) }
        val weight = if (snapshot.usesScale) "${maxOf(snapshot.weight, 0.0).toInt()} g" else null
        return listOfNotNull(step, weight, next).joinToString(" · ")
    }
    val detail = when (snapshot.phase) {
        BrewPhase.DOSING -> tr("{weight} of {dose}", "weight" to num1(maxOf(snapshot.weight, 0.0)), "dose" to dose.grams1())
        BrewPhase.ARMED -> recipe.steps.firstOrNull()?.headline
        else -> brewer
    }
    return listOfNotNull(title, detail).joinToString(" · ")
}
