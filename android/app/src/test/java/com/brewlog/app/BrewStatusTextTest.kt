package com.brewlog.app

import com.brewlog.app.brewing.BrewPhase
import com.brewlog.app.brewing.BrewSnapshot
import com.brewlog.app.brewing.StepCountdown
import com.brewlog.app.brewing.isPreparing
import com.brewlog.app.brewing.notificationText
import com.brewlog.app.brewing.prepareTitle
import com.brewlog.app.brewing.stepCountdown
import com.brewlog.app.domain.BrewMethod
import com.brewlog.app.domain.Recipe
import com.brewlog.app.domain.RecipeStep
import com.brewlog.app.domain.StepKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The notification is there from "Start brew" on: it says what to do and with which brewer, then follows the brew. */
class BrewStatusTextTest {
    private val recipe = Recipe(id = "t", name = "Test", steps = listOf(RecipeStep(StepKind.BLOOM, 0.0, 40.0), RecipeStep(StepKind.POUR, 30.0, 120.0)))

    private fun text(phase: BrewPhase, weight: Double = 0.0, scale: Boolean = true, step: Int? = null) = notificationText(
        recipe, BrewSnapshot(phase = phase, weight = weight, usesScale = scale, currentStepIndex = step),
        prepareTitle(phase, espresso = false, followsMachine = false, scaleReady = scale), "Hario Switch 02", 15.0,
    )

    @Test fun everyStepOfAPourOver() {
        assertEquals("Rinse the paper · Hario Switch 02", text(BrewPhase.RINSING))
        assertEquals("Pour in the beans · 9.4 of 15.0 g", text(BrewPhase.DOSING, weight = 9.4))
        assertEquals("Put it on the scale · Hario Switch 02", text(BrewPhase.PREPARING))
        assertEquals("Add the coffee · Hario Switch 02", text(BrewPhase.PREPARING, scale = false))
        assertEquals("Start pouring · Bloom to 40 g", text(BrewPhase.ARMED))
        assertEquals("Pour to 120 g · 87 g · Then: Target time", text(BrewPhase.BREWING, weight = 87.6, step = 1))
        assertEquals("Pour to 120 g · Then: Target time", text(BrewPhase.BREWING, scale = false, step = 1))
    }

    /** Down to the next step, then to the target time. Same numbers as LiveActivityStateTests in PourTests.swift. */
    @Test fun countsDownToTheNextStep() {
        fun snapshot(elapsed: Double, step: Int, next: Int?) =
            BrewSnapshot(phase = BrewPhase.BREWING, elapsed = elapsed, usesScale = true, weight = 47.0, currentStepIndex = step, nextStepIndex = next)
        val recipe = recipe.copy(targetTime = 135.0)
        assertEquals(StepCountdown(30.0, 9.0, "Pour to 120 g"), stepCountdown(recipe, snapshot(21.0, 0, 1)))
        assertEquals(StepCountdown(105.0, 95.0, "Target time"), stepCountdown(recipe, snapshot(40.0, 1, null)))
        assertNull("past the target time the brew time counts up", stepCountdown(recipe, snapshot(140.0, 1, null)))
        assertNull("a shot counts up", stepCountdown(recipe.copy(method = BrewMethod.ESPRESSO), snapshot(21.0, 0, 1)))
        assertEquals("Bloom to 40 g · 47 g · Then: Pour to 120 g", notificationText(recipe, snapshot(21.0, 0, 1), "", null, 15.0))
    }

    @Test fun preparingEndsWithReady() {
        assertEquals(listOf(BrewPhase.PREPARING, BrewPhase.RINSING, BrewPhase.DOSING).sorted(), BrewPhase.entries.filter { it.isPreparing }.sorted())
    }
}
