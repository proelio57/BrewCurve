package com.brewlog.app

import com.brewlog.app.domain.AfterSteaming
import com.brewlog.app.domain.AppSettings
import com.brewlog.app.domain.SteamRules
import com.brewlog.app.domain.SteamWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class Reading(val pressure: Double, val temperature: Double)

private class Point(val second: Int, val bar: Double, val celsius: Double)

/** Made-up boiler readings, one a second, between the given points. */
private fun curve(vararg points: Point): List<Reading> = points.toList().zipWithNext().flatMap { (a, b) ->
    (a.second until b.second).map { t ->
        val x = (t - a.second).toDouble() / (b.second - a.second)
        // The sensors aren't perfectly calm.
        val noise = if (t % 2 == 0) 0.05 else -0.05
        Reading(a.bar + (b.bar - a.bar) * x + noise, a.celsius + (b.celsius - a.celsius) * x + noise)
    }
}

/** Hot at 0 s, valve open from 10 to 40 s, then closed. */
private val milk = curve(Point(0, 3.5, 148.0), Point(10, 3.5, 148.0), Point(20, 2.0, 140.0), Point(40, 1.6, 134.0),
    Point(60, 3.0, 144.0), Point(70, 3.4, 147.0))

/** When steaming counts as done. Same curves as SteamWatchTests in PowerRulesTests.swift. */
class SteamWatchTest {
    /** The seconds at which steaming was reported as done. */
    private fun done(readings: List<Reading>): List<Int> {
        val watch = SteamWatch()
        return readings.indices.filter { watch.update(readings[it].pressure, readings[it].temperature, it * 1_000L) }
    }

    @Test fun doneOnceSoonAfterTheValveCloses() {
        assertTrue(done(milk).single() in 41..55)
    }

    @Test fun clearingTheWandIsNoSteaming() {
        assertEquals(emptyList<Int>(), done(curve(Point(0, 3.5, 148.0), Point(10, 3.5, 148.0), Point(14, 2.5, 145.0),
            Point(24, 3.5, 148.0), Point(60, 3.5, 148.0))))
    }

    @Test fun clearingTheWandFirstDoesNotHideTheSteaming() {
        assertEquals(1, done(curve(Point(0, 3.5, 148.0), Point(10, 3.5, 148.0), Point(14, 2.5, 145.0), Point(24, 3.5, 148.0),
            Point(40, 3.5, 148.0), Point(50, 2.0, 140.0), Point(70, 1.6, 134.0), Point(90, 3.0, 144.0), Point(100, 3.4, 147.0))).size)
    }

    @Test fun heatingUpAfterTheShotIsNoSteaming() {
        // What is left of the shot's pressure goes, the boiler dips, then heats and builds up steam.
        assertEquals(emptyList<Int>(), done(curve(Point(0, 7.0, 92.0), Point(3, 1.0, 91.0), Point(20, 0.2, 90.0),
            Point(60, 0.8, 118.0), Point(120, 3.5, 148.0), Point(180, 3.5, 148.0))))
    }

    @Test fun aClosedBoilerCoolingAfterOvershootingIsNoSteaming() {
        assertEquals(emptyList<Int>(), done(curve(Point(0, 4.2, 153.0), Point(90, 3.2, 146.0), Point(120, 3.9, 151.0),
            Point(210, 3.2, 146.0), Point(240, 3.9, 151.0))))
    }

    @Test fun openingTheValveLessForAMomentGoesOn() {
        // Up a little for 3 s in the middle, then on to the end.
        assertEquals(1, done(curve(Point(0, 3.5, 148.0), Point(10, 3.5, 148.0), Point(20, 2.0, 140.0), Point(30, 1.8, 138.0),
            Point(32, 2.6, 138.0), Point(34, 1.8, 137.0), Point(45, 1.6, 134.0), Point(65, 3.0, 144.0), Point(75, 3.4, 147.0))).size)
    }

    @Test fun pressureAloneIsNotEnough() {
        assertEquals(emptyList<Int>(), done(curve(Point(0, 3.5, 148.0), Point(10, 3.5, 148.0), Point(20, 2.0, 148.0),
            Point(40, 1.6, 148.0), Point(60, 3.0, 148.0), Point(70, 3.4, 148.0))))
    }

    @Test fun theSecondPitcherCountsAgain() {
        assertEquals(2, done(milk + milk).size)
    }

    @Test fun aPauseWithoutReadingsStartsOver() {
        val watch = SteamWatch()
        milk.take(35).forEachIndexed { i, r -> watch.update(r.pressure, r.temperature, i * 1_000L) }
        assertTrue(watch.valveOpen)
        assertFalse(watch.update(3.4, 147.0, 600_000))
        assertFalse(watch.valveOpen)
    }
}

/** What follows after steaming. Modes: 0 standby, 1 brew, 2 steam. */
class SteamRulesTest {
    private val rules = SteamRules()

    private fun SteamRules.mode(mode: Int?, second: Int) = update(mode, null, null, second * 1_000L)

    @Test fun asksToSwitchOffOnceBackFromSteam() {
        rules.mode(1, 0)
        rules.steamChosen()
        assertNull(rules.mode(2, 1))
        assertEquals(SteamRules.Action.ASK_SWITCH_OFF, rules.mode(1, 120))
        assertNull(rules.mode(2, 130))
        assertNull(rules.mode(1, 200))
    }

    @Test fun aLostConnectionInBetweenStillAsks() {
        rules.mode(1, 0)
        rules.steamChosen()
        rules.mode(2, 1)
        assertNull(rules.mode(null, 60))
        assertEquals(SteamRules.Action.ASK_SWITCH_OFF, rules.mode(1, 120))
    }

    @Test fun standbyLeavesNothingToAsk() {
        rules.mode(1, 0)
        rules.steamChosen()
        rules.mode(2, 1)
        assertNull(rules.mode(0, 60))
        assertNull(rules.mode(1, 120))
    }

    @Test fun theClosedSteamValveIsReportedAndBackToBrewDoesNotAskAgain() {
        rules.mode(1, 0)
        rules.steamChosen()
        val actions = milk.mapIndexedNotNull { i, r -> rules.update(2, r.pressure, r.temperature, (i + 1) * 1_000L) }
        assertEquals(listOf(SteamRules.Action.STEAMED), actions)
        assertNull(rules.mode(1, 500))
    }

    @Test fun theSameCurveInBrewModeIsNoSteaming() {
        milk.forEachIndexed { i, r -> assertNull(rules.update(1, r.pressure, r.temperature, i * 1_000L)) }
    }
}

/** Settings → After the shot → After steaming: asks until "Switch off" was the answer twice in a row. */
class AfterSteamingTest {
    private fun AppSettings.answer(switchOff: Boolean) = AfterSteaming.answered(this, switchOff)

    @Test fun twiceSwitchOffMakesItTheRule() {
        assertFalse(AfterSteaming.learnsNext(AppSettings()))
        val once = AppSettings().answer(true)
        assertEquals(AfterSteaming.ASK, once.afterSteaming)
        assertTrue(AfterSteaming.learnsNext(once))
        assertEquals(AfterSteaming.SWITCH_OFF, once.answer(true).afterSteaming)
    }

    @Test fun notNowStartsTheCountAgain() {
        assertEquals(AfterSteaming.ASK, AppSettings().answer(true).answer(false).answer(true).afterSteaming)
    }

    @Test fun askingAgainAsksTwiceAgain() {
        val asking = AppSettings().answer(true).answer(true).copy(afterSteaming = AfterSteaming.ASK)
        assertFalse(AfterSteaming.learnsNext(asking))
    }
}
