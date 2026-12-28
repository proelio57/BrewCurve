package com.brewlog.app

import com.brewlog.app.brewing.BrewPhase
import com.brewlog.app.brewing.BrewSession
import com.brewlog.app.data.BrewSetupState
import com.brewlog.app.data.SettingsRepository
import com.brewlog.app.data.SetupScope
import com.brewlog.app.domain.AfterShot
import com.brewlog.app.domain.AfterSteaming
import com.brewlog.app.domain.AppSettings
import com.brewlog.app.domain.MilkStep
import com.brewlog.app.domain.MilkTiming
import com.brewlog.app.domain.Recipe
import com.brewlog.app.domain.RecipeLibrary
import com.brewlog.app.domain.SteamAfterShot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milk drinks: milk in the recipe, the switch, what happens after the shot, the milk step. Twin of MilkDrinkTests.swift. */
class MilkDrinkTest {
    private val presets = bundledRecipes()
    private val plain = espresso("custom-plain")
    private val flatWhite = espresso("custom-flat-white", milk = 120.0)

    private fun espresso(id: String, milk: Double? = null) = presets.first { it.method.isEspresso }.copy(id = id, milk = milk)

    private fun action(milkDrink: Boolean, canSteam: Boolean = true, canSwitchOff: Boolean = true,
                       setting: SteamAfterShot = SteamAfterShot.ASK, timing: MilkTiming = MilkTiming.AFTER) =
        AfterShot.action(milkDrink, canSteam, canSwitchOff, setting, timing)

    @Test fun aMilkDrinkSteamsWhateverTheEspressoSetting() {
        SteamAfterShot.entries.forEach { assertEquals(AfterShot.STEAM_AND_MILK, action(true, setting = it)) }
        assertEquals(AfterShot.MILK, action(true, canSteam = false, canSwitchOff = false))
    }

    @Test fun milkWeighedBeforeTheShotOnlySteamsAfterIt() {
        assertEquals(AfterShot.STEAM, action(true, timing = MilkTiming.BEFORE))
        assertEquals(AfterShot.NOTHING, action(true, canSteam = false, timing = MilkTiming.BEFORE))
        assertEquals(AfterShot.ASK_SWITCH_OFF, action(false, timing = MilkTiming.BEFORE))
    }

    @Test fun anEspressoFollowsTheSettingAndNeverSteams() {
        assertEquals(AfterShot.ASK_SWITCH_OFF, action(false))
        assertEquals(AfterShot.SWITCH_OFF, action(false, setting = SteamAfterShot.SWITCH_OFF))
        assertEquals(AfterShot.NOTHING, action(false, setting = SteamAfterShot.OFF))
        assertEquals(AfterShot.NOTHING, action(false, canSteam = false, canSwitchOff = false))
    }

    @Test fun theOldSteamSettingReadsAsAsk() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("steamAfterShot", "steam").apply()
        assertEquals(SteamAfterShot.ASK, SettingsRepository(prefs).current.steamAfterShot)
    }

    @Test fun theSettingsSurviveARestart() {
        val prefs = FakeSharedPreferences()
        SettingsRepository(prefs).update {
            it.copy(steamAfterShot = SteamAfterShot.SWITCH_OFF, milkTiming = MilkTiming.BEFORE,
                afterSteaming = AfterSteaming.LEAVE_ON, steamAnswers = 1)
        }
        val read = SettingsRepository(prefs).current
        assertEquals(SteamAfterShot.SWITCH_OFF, read.steamAfterShot)
        assertEquals(MilkTiming.BEFORE, read.milkTiming)
        assertEquals(AfterSteaming.LEAVE_ON, read.afterSteaming)
        assertEquals(1, read.steamAnswers)
    }

    @Test fun recipeMilkDecodes() {
        fun decode(json: String) = RecipeLibrary.json.decodeFromString(Recipe.serializer(), json)
        val recipe = decode("""{"name":"Flat White","method":"espresso","dose":18,"water":36,"milk":120,"steps":[]}""")
        assertEquals(120.0, recipe.milk!!, 0.0)
        assertTrue(recipe.isMilkDrink)
        assertFalse(decode("""{"name":"Espresso","method":"espresso","dose":18,"water":36,"steps":[]}""").isMilkDrink)
    }

    @Test fun theScaledRecipeCarriesTheSetupMilk() {
        val setup = BrewSetupState(FakeSharedPreferences(), presets, SetupScope.ESPRESSO)
        setup.select(flatWhite)
        assertEquals(120.0, setup.scaledRecipe.milk!!, 0.0)
        setup.milk = 0.0
        assertNull(setup.scaledRecipe.milk)
    }

    @Test fun theSwitchIsRememberedAfterARestart() {
        val prefs = FakeSharedPreferences()
        val own = listOf(plain, flatWhite)
        // Own recipes come back from the store after the launch.
        fun launch() = BrewSetupState(prefs, presets, SetupScope.ESPRESSO)

        launch().select(plain)
        launch().switchMilk(on = true)
        assertEquals(MilkStep.DEFAULT_MILK, launch().milk, 0.0)
        launch().setMilkByHand(180.0)
        assertEquals(180.0, launch().milk, 0.0)
        var setup = launch().apply { restoreCustom(own) }
        assertEquals("custom-plain", setup.recipe.id)
        assertEquals(180.0, setup.milk, 0.0)

        setup.switchMilk(on = false)
        assertEquals(0.0, launch().milk, 0.0)
        setup.switchMilk(on = true)
        assertEquals("the last amount comes back", 180.0, setup.milk, 0.0)

        // Switched off for a recipe with milk.
        setup.select(flatWhite)
        setup.switchMilk(on = false)
        setup = launch().apply { restoreCustom(own) }
        assertEquals("custom-flat-white", setup.recipe.id)
        assertEquals(0.0, setup.milk, 0.0)
    }

    @Test fun withNothingRememberedTheRecipesMilkCounts() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("espresso.recipeID", flatWhite.id).apply()
        val setup = BrewSetupState(prefs, presets, SetupScope.ESPRESSO)
        setup.restoreCustom(listOf(flatWhite))
        assertEquals(120.0, setup.milk, 0.0)
    }

    @Test fun anotherRecipeKeepsTheSwitchUnlessItHasMilk() {
        val setup = BrewSetupState(FakeSharedPreferences(), presets, SetupScope.ESPRESSO)
        setup.select(flatWhite)
        assertEquals(120.0, setup.milk, 0.0)
        setup.select(plain)
        assertEquals("the milk was the recipe's, not set by hand", 0.0, setup.milk, 0.0)

        setup.setMilkByHand(180.0)
        setup.select(espresso("custom-other"))
        assertEquals(180.0, setup.milk, 0.0)
        setup.select(flatWhite)
        assertEquals(120.0, setup.milk, 0.0)
        setup.select(plain)
        assertEquals(180.0, setup.milk, 0.0)
    }

    @Test fun milkDrinkSwitchedDuringTheShot() {
        val session = BrewSession(plain, FakeScale(), { AppSettings(weighBeansFirst = false) }, {}, clock = { 0L })
        session.setMilk(150.0)
        session.ready()
        session.stepBack()
        assertEquals("Back goes to the planned recipe, with the milk", 150.0, session.recipe.milk!!, 0.0)
        session.ready()
        session.startManually()
        assertEquals(BrewPhase.BREWING, session.phase)
        session.setMilk(null)
        assertFalse(session.recipe.isMilkDrink)
        assertNull(session.state.value.milk)
        session.setMilk(150.0)
        assertEquals(150.0, session.state.value.milk!!, 0.0)
        assertEquals(BrewPhase.BREWING, session.phase)
    }

    @Test fun milkStepValues() {
        assertEquals(0.5, MilkStep.progress(60.0, 120.0), 0.0)
        assertEquals(1.0, MilkStep.progress(200.0, 120.0), 0.0)
        assertEquals(0.0, MilkStep.progress(-3.0, 120.0), 0.0)
        assertEquals(118.3, MilkStep.recorded(118.26)!!, 1e-9)
        assertNull(MilkStep.recorded(0.4))
    }
}
