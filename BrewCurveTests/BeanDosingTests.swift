import XCTest
@testable import BrewLog

/// Weighing the beans. Same scenarios as DosingAndAdviceTest.kt.
final class BeanDosingTests: XCTestCase {
    override func setUp() { Lang.current = "en" }

    func testDoseStatus() {
        XCTAssertEqual(BeanDosing.status(weight: 0.2, dose: 15), .empty)
        XCTAssertEqual(BeanDosing.status(weight: 12, dose: 15), .under)
        XCTAssertEqual(BeanDosing.status(weight: 14.8, dose: 15), .onTarget)
        XCTAssertEqual(BeanDosing.status(weight: 15.2, dose: 15), .onTarget)
        XCTAssertEqual(BeanDosing.status(weight: 15.5, dose: 15), .over)
        XCTAssertEqual(BeanDosing.status(weight: .nan, dose: 15), .empty)
    }

    func testDoseProgressIsClamped() {
        XCTAssertEqual(BeanDosing.progress(weight: 7.5, dose: 15), 0.5, accuracy: 0.001)
        XCTAssertEqual(BeanDosing.progress(weight: 20, dose: 15), 1)
        XCTAssertEqual(BeanDosing.progress(weight: -2, dose: 15), 0)
        XCTAssertEqual(BeanDosing.progress(weight: 5, dose: 0), 0)
    }

    func testAcceptedDoseUsesTheReadingOrFallsBack() {
        XCTAssertEqual(BeanDosing.acceptedDose(weight: 15.26, planned: 15), 15.3)
        XCTAssertEqual(BeanDosing.acceptedDose(weight: 0.1, planned: 15), 15)
        XCTAssertEqual(BeanDosing.acceptedDose(weight: 900, planned: 15), 15)
        XCTAssertEqual(BeanDosing.acceptedDose(weight: .infinity, planned: 15), 15)
    }

    func testRecipeFollowsTheWeighedDoseFromHalfAGram() throws {
        let recipe = try XCTUnwrap(RecipeLibrary.preset(id: "everyday-3-pour"))
        XCTAssertEqual(BeanDosing.recipe(recipe, forDose: recipe.dose + 0.4), recipe, "under 0.5 g the plan stays")
        XCTAssertEqual(BeanDosing.recipe(recipe, forDose: recipe.dose - 0.3), recipe)
        let more = BeanDosing.recipe(recipe, forDose: recipe.dose + 1)
        XCTAssertEqual(more.dose, recipe.dose + 1)
        XCTAssertEqual(more.water, (recipe.water * (recipe.dose + 1) / recipe.dose).rounded())
        XCTAssertEqual(more.steps.map(\.time), recipe.steps.map(\.time), "times stay")
        XCTAssertEqual(BeanDosing.recipe(recipe, forDose: recipe.dose - 0.5).dose, recipe.dose - 0.5)
    }

    func testPlusAndMinusGoToTheNextHalfGram() {
        XCTAssertEqual([17.7, 18, 18.5].map { BeanDosing.stepped($0, up: true) }, [18, 18.5, 19])
        XCTAssertEqual([18.3, 18, 17.5].map { BeanDosing.stepped($0, up: false) }, [18, 17.5, 17])
    }

    func testSettledWeightIgnoresLiftingAndPouring() {
        func readings(_ grams: (Int) -> Double) -> [(t: TimeInterval, grams: Double)] {
            (0..<10).map { index -> (t: TimeInterval, grams: Double) in (t: Double(index) * 0.1, grams: grams(index)) }
        }
        let steady = readings { $0 % 2 == 0 ? 15.15 : 15.05 }
        XCTAssertEqual(BeanDosing.stableWeight(steady, now: 0.9) ?? 0, 15.1, accuracy: 0.01)
        let lifting = readings { 15.0 - Double($0) * 1.5 }
        XCTAssertNil(BeanDosing.stableWeight(lifting, now: 0.9))
        XCTAssertNil(BeanDosing.stableWeight(Array(steady.prefix(3)), now: 0.2), "too few readings")
        let empty = readings { _ in 0.1 }
        XCTAssertNil(BeanDosing.stableWeight(empty, now: 0.9), "an empty scale isn't a dose")
    }

    // MARK: Dose and yield changed by hand before the shot

    private func espressoSetup() throws -> BrewSetup {
        let setup = BrewSetup(scope: .espresso, defaults: try XCTUnwrap(UserDefaults(suiteName: UUID().uuidString)))
        var recipe = try XCTUnwrap(RecipeLibrary.presets.first { $0.method.isEspresso })
        recipe.dose = 18
        recipe.water = 36
        recipe.steps = [RecipeStep(kind: .preinfuse, time: 0), RecipeStep(kind: .extract, time: 8, target: 36)]
        setup.select(recipe)
        return setup
    }

    func testYieldFollowsTheDoseAlsoWhenSetByHand() throws {
        let setup = try espressoSetup()
        let session = BrewSession(recipe: setup.scaledRecipe, scale: ScaleManager(), machine: MachineManager(), quiet: true)
        setup.dose = 20
        session.setDose(20, recipe: setup.recipe(forDose:))
        XCTAssertEqual(session.dose, 20)
        XCTAssertEqual(session.recipe.water, 40)
        setup.setYield(50, forDose: 20)
        session.updateRecipe(setup.recipe(forDose:))
        XCTAssertEqual(session.dose, 20)
        XCTAssertEqual(session.recipe.water, 50)
        XCTAssertEqual(session.recipe.steps[1].target, 50)
        session.setDose(18, recipe: setup.recipe(forDose:))
        XCTAssertEqual(session.recipe.water, 45)

        setup.setYield(36, forDose: 18)
        XCTAssertNil(setup.yieldRatio, "the recipe's own yield again")
        setup.setYield(45, forDose: 18)
        setup.select(setup.recipe)
        XCTAssertEqual(setup.scaledRecipe.water, 36, "another recipe starts without the change")
    }

    func testDoseAndYieldAreFixedAfterReady() throws {
        let setup = try espressoSetup()
        let session = BrewSession(recipe: setup.scaledRecipe, scale: ScaleManager(), machine: MachineManager(), quiet: true)
        session.ready()
        session.setDose(20, recipe: setup.recipe(forDose:))
        setup.setYield(50, forDose: 18)
        session.updateRecipe(setup.recipe(forDose:))
        XCTAssertEqual(session.dose, 18)
        XCTAssertEqual(session.recipe.water, 36)
    }
}
