import XCTest
@testable import BrewLog

/// Milk drinks: milk in the recipe, what happens after the shot, the milk step.
final class MilkDrinkTests: XCTestCase {
    func testMilkDrinkSteamsWhateverTheEspressoSetting() {
        for setting in SteamAfterShot.allCases {
            XCTAssertEqual(AfterShot.action(milkDrink: true, canSteam: true, canSwitchOff: true, setting: setting),
                           .steamAndMilk)
        }
        XCTAssertEqual(AfterShot.action(milkDrink: true, canSteam: false, canSwitchOff: false, setting: .ask), .milk)
    }

    func testMilkWeighedBeforeTheShotOnlySteamsAfterIt() {
        XCTAssertEqual(AfterShot.action(milkDrink: true, canSteam: true, canSwitchOff: true, setting: .ask, milkTiming: .before), .steam)
        XCTAssertEqual(AfterShot.action(milkDrink: true, canSteam: false, canSwitchOff: true, setting: .ask, milkTiming: .before), .nothing)
        XCTAssertEqual(AfterShot.action(milkDrink: false, canSteam: true, canSwitchOff: true, setting: .ask, milkTiming: .before), .askSwitchOff)
    }

    func testEspressoFollowsTheSettingAndNeverSteams() {
        XCTAssertEqual(AfterShot.action(milkDrink: false, canSteam: true, canSwitchOff: true, setting: .ask), .askSwitchOff)
        XCTAssertEqual(AfterShot.action(milkDrink: false, canSteam: true, canSwitchOff: true, setting: .switchOff), .switchOff)
        XCTAssertEqual(AfterShot.action(milkDrink: false, canSteam: true, canSwitchOff: true, setting: .off), .nothing)
        XCTAssertEqual(AfterShot.action(milkDrink: false, canSteam: false, canSwitchOff: false, setting: .ask), .nothing)
    }

    func testTheOldSteamSettingReadsAsAsk() {
        restoreSettings(SettingsKey.steamAfterShot)
        UserDefaults.standard.set("steam", forKey: SettingsKey.steamAfterShot)
        XCTAssertEqual(SteamAfterShot.current, .ask)
    }

    func testRecipeMilkDecodesAndValidates() throws {
        let json = #"{"name":"Flat White","method":"espresso","dose":18,"water":36,"milk":120,"steps":[]}"#
        let recipe = try JSONDecoder().decode(Recipe.self, from: Data(json.utf8))
        XCTAssertEqual(recipe.milk, 120)
        XCTAssertTrue(recipe.isMilkDrink)

        let plain = #"{"name":"Espresso","method":"espresso","dose":18,"water":36,"steps":[]}"#
        XCTAssertFalse(try JSONDecoder().decode(Recipe.self, from: Data(plain.utf8)).isMilkDrink)

        var zero = recipe
        zero.milk = 0
        XCTAssertNil(zero.validated().milk)
    }

    func testScaledRecipeCarriesTheSetupMilk() throws {
        let setup = BrewSetup(scope: .espresso, defaults: UserDefaults(suiteName: UUID().uuidString)!)
        var recipe = try XCTUnwrap(RecipeLibrary.presets.first { $0.method.isEspresso })
        recipe.milk = 120
        setup.select(recipe)
        XCTAssertEqual(setup.scaledRecipe.milk, 120)
        setup.milk = 0
        XCTAssertNil(setup.scaledRecipe.milk)
    }

    private func espressoRecipe(id: String, milk: Double? = nil) throws -> Recipe {
        var recipe = try XCTUnwrap(RecipeLibrary.presets.first { $0.method.isEspresso })
        recipe.id = id
        recipe.milk = milk
        return recipe
    }

    func testTheSwitchIsRememberedAfterARestart() throws {
        let defaults = try XCTUnwrap(UserDefaults(suiteName: UUID().uuidString))
        func launch() -> BrewSetup { BrewSetup(scope: .espresso, defaults: defaults) }
        let plain = try espressoRecipe(id: "custom-plain")
        let flatWhite = try espressoRecipe(id: "custom-flat-white", milk: 120)

        let first = launch()
        first.restore(flatWhite)
        XCTAssertEqual(first.milk, 120, "nothing remembered yet: the recipe's milk")
        first.select(plain)

        launch().switchMilk(on: true)
        XCTAssertEqual(launch().milk, MilkStep.defaultMilk)
        launch().setMilkByHand(180)
        XCTAssertEqual(launch().milk, 180)
        var setup = launch()
        setup.restore(plain)
        XCTAssertEqual(setup.milk, 180, "an own recipe comes back from the store after the launch")

        setup.switchMilk(on: false)
        XCTAssertEqual(launch().milk, 0)
        setup.switchMilk(on: true)
        XCTAssertEqual(setup.milk, 180, "the last amount comes back")

        // Switched off for a recipe with milk.
        setup.select(flatWhite)
        setup.switchMilk(on: false)
        setup = launch()
        setup.restore(flatWhite)
        XCTAssertEqual(setup.milk, 0)
    }

    func testAnotherRecipeKeepsTheSwitchUnlessItHasMilk() throws {
        let setup = BrewSetup(scope: .espresso, defaults: try XCTUnwrap(UserDefaults(suiteName: UUID().uuidString)))
        let plain = try espressoRecipe(id: "custom-plain")
        let flatWhite = try espressoRecipe(id: "custom-flat-white", milk: 120)
        setup.select(flatWhite)
        XCTAssertEqual(setup.milk, 120)
        setup.select(plain)
        XCTAssertEqual(setup.milk, 0, "the milk was the recipe's, not set by hand")

        setup.setMilkByHand(180)
        setup.select(try espressoRecipe(id: "custom-other"))
        XCTAssertEqual(setup.milk, 180)
        setup.select(flatWhite)
        XCTAssertEqual(setup.milk, 120)
        setup.select(plain)
        XCTAssertEqual(setup.milk, 180)
    }

    func testMilkDrinkSwitchedDuringTheShot() throws {
        let session = BrewSession(recipe: try espressoRecipe(id: "custom-plain"), scale: ScaleManager(),
                                  machine: MachineManager(), quiet: true)
        session.setMilk(150)
        session.ready()
        session.stepBack()
        XCTAssertEqual(session.recipe.milk, 150, "Back goes to the planned recipe, with the milk")
        session.ready()
        session.startManually()
        XCTAssertEqual(session.phase, .brewing)
        session.setMilk(nil)
        XCTAssertFalse(session.recipe.isMilkDrink)
        session.setMilk(150)
        XCTAssertEqual(session.recipe.milk, 150)
        XCTAssertEqual(session.phase, .brewing)
    }

    func testMilkStepValues() {
        XCTAssertEqual(MilkStep.progress(weight: 60, target: 120), 0.5)
        XCTAssertEqual(MilkStep.progress(weight: 200, target: 120), 1)
        XCTAssertEqual(MilkStep.progress(weight: -3, target: 120), 0)
        XCTAssertEqual(MilkStep.recorded(118.26), 118.3)
        XCTAssertNil(MilkStep.recorded(0.4))
    }
}
