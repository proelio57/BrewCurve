import XCTest
@testable import BrewLog

/// How to pour (from the recipe), and the lights before a step.
final class PourTests: XCTestCase {
    private func style(_ note: String?, pour: PourStyle? = nil) -> PourStyle {
        RecipeStep(kind: .pour, time: 30, target: 120, note: note, pour: pour).pourStyle
    }

    private var recipe: Recipe {
        var recipe = RecipeLibrary.blankRecipe()
        recipe.water = 220
        recipe.targetTime = 135
        recipe.flowMin = 6
        recipe.flowMax = 10
        recipe.steps = [RecipeStep(kind: .bloom, time: 0, target: 40), RecipeStep(kind: .pour, time: 30, target: 120),
                        RecipeStep(kind: .pour, time: 60, target: 220, pour: .straight)]
        return recipe
    }

    func testCirclesUnlessTheRecipeSaysOtherwise() {
        let notes: [String?] = [nil, "", "Gentle pour.", "Pour to 60 % of the water.", "Pour in concentric circles from center out.",
                                "Kreisend von der Mitte nach außen.", "Pour straight away."]
        for note in notes { XCTAssertEqual(style(note), .circular, note ?? "no note") }
    }

    func testStraightFromTheNote() {
        for note in ["Pour central stream to 250 g.", "Final pour: 65 g center pour.", "Gentle 40 g bloom in the centre.",
                     "Straight pour.", "In die Mitte gießen."] {
            XCTAssertEqual(style(note), .straight, note)
        }
    }

    func testTheStepsOwnSettingComesFirstAndIsSaved() throws {
        XCTAssertEqual(style("Slow circles", pour: .straight), .straight)
        let copy = try JSONDecoder().decode(Recipe.self, from: JSONEncoder().encode(recipe)).validated()
        XCTAssertEqual(copy.steps.map(\.pour), [nil, nil, .straight])
    }

    func testPourTimeWithoutAScale() {
        XCTAssertEqual([0, 4, 6, 26, 28, 39, 41].map { recipe.isPourTime($0) }, [true, true, false, false, true, true, false])
    }

    func testLightsCountTheLastThreeSecondsAndTurnGreen() {
        XCTAssertEqual([26.9, 27, 27.9, 28, 29.5, 29.99].map { recipe.startLights($0).on }, [0, 1, 1, 2, 3, 3])
        XCTAssertEqual(recipe.startLights(28).count, 2)
        XCTAssertEqual(recipe.startLights(30.2), StartLightState(on: 3, go: true))
        XCTAssertNil(recipe.startLights(30.2).count)
        XCTAssertEqual(recipe.startLights(31), StartLightState())
        XCTAssertEqual(recipe.startLights(0), StartLightState(), "the start of the brew isn't counted")
        XCTAssertEqual(recipe.startLights(133.5).on, 2, "the end of the brew is")
        XCTAssertEqual(recipe.startLights(140).on, 0)
    }
}

/// What the Lock Screen shows from "Start brew" on, before the timer runs.
final class LiveActivityStateTests: XCTestCase {
    override func setUp() {
        restoreSettings(SettingsKey.demoScale, SettingsKey.rinsePaper, SettingsKey.weighBeansFirst)
        UserDefaults.standard.set(true, forKey: SettingsKey.rinsePaper)
        UserDefaults.standard.set(true, forKey: SettingsKey.weighBeansFirst)
    }

    func testEveryStepBeforeThePour() {
        let scale = ScaleManager()
        scale.isDemo = true
        var recipe = RecipeLibrary.blankRecipe()
        recipe.method = .hybrid
        let session = BrewSession(recipe: recipe, brewerName: "Hario Switch 02", scale: scale, machine: MachineManager(), quiet: true)
        session.activate()
        defer { session.deactivate() }

        var state = session.liveActivityState()
        XCTAssertTrue(state.isWaiting, "no timer yet")
        XCTAssertEqual(state.stepTitle, "Rinse the paper")
        XCTAssertEqual(state.shortTitle, "Rinse")
        XCTAssertNil(state.weight)
        XCTAssertEqual(session.stages, ["Rinse", "Beans", "Pour"])

        session.rinseDone()
        state = session.liveActivityState()
        XCTAssertEqual(state.shortTitle, "Beans")
        XCTAssertTrue(state.isDosing)
        XCTAssertEqual(state.pourTarget, recipe.dose)

        session.skipDosing()
        XCTAssertEqual(session.liveActivityState().shortTitle, "Set up")

        session.ready()
        state = session.liveActivityState()
        XCTAssertEqual(state.stepTitle, "Start pouring")
        XCTAssertEqual(state.nextLabel, recipe.steps.first?.headline)
        XCTAssertTrue(state.isWaiting)

        session.startManually()
        state = session.liveActivityState()
        XCTAssertFalse(state.isWaiting)
        XCTAssertEqual(state.dose, session.dose)
    }

    /// The time runs down to the next step, then to the target time. Same numbers as BrewStatusTextTest.kt.
    private func brewing(_ method: BrewMethod) -> (at: (TimeInterval) -> BrewActivityAttributes.ContentState, end: () -> Void) {
        var recipe = RecipeLibrary.blankRecipe()
        recipe.method = method
        recipe.targetTime = 135
        recipe.steps = [RecipeStep(kind: .bloom, time: 0, target: 40), RecipeStep(kind: .pour, time: 30, target: 120)]
        let start = Date()
        var now = start
        let session = BrewSession(recipe: recipe, scale: ScaleManager(), machine: MachineManager(), clock: { now }, quiet: true)
        session.startManually()
        return ({ seconds in
            now = start + seconds
            session.tick()
            return session.liveActivityState()
        }, { session.deactivate() })
    }

    func testCountsDownToTheNextStep() {
        let brew = brewing(.hybrid)
        defer { brew.end() }
        func countdown(_ seconds: TimeInterval) -> [TimeInterval]? {
            let state = brew.at(seconds)
            guard let start = state.startDate else { return nil }
            return state.countdown.map { [$0.lowerBound.timeIntervalSince(start), $0.upperBound.timeIntervalSince(start)] }
        }
        XCTAssertEqual(countdown(21), [0, 30])
        XCTAssertEqual(countdown(40), [30, 135])
        XCTAssertNil(countdown(140), "past the target time the brew time counts up")
    }

    func testAShotCountsUp() {
        let brew = brewing(.espresso)
        defer { brew.end() }
        XCTAssertNil(brew.at(10).countdown)
    }
}

/// The beans on the scale while the paper is rinsed. Same scenarios as DosingAndAdviceTest.kt.
final class RinsingDoseTests: XCTestCase {
    private var now = Date()

    override func setUp() {
        restoreSettings(SettingsKey.demoScale, SettingsKey.rinsePaper, SettingsKey.weighBeansFirst)
        UserDefaults.standard.set(true, forKey: SettingsKey.rinsePaper)
        UserDefaults.standard.set(true, forKey: SettingsKey.weighBeansFirst)
    }

    /// A session at the rinsing step, with each of the weights on the scale for more than a second.
    private func rinsing(_ weights: [Double]) -> (BrewSession, ScaleManager) {
        let scale = ScaleManager()
        scale.isDemo = true
        var recipe = RecipeLibrary.blankRecipe()
        recipe.dose = 15
        let session = BrewSession(recipe: recipe, scale: scale, machine: MachineManager(), quiet: true)
        session.activate()
        for grams in weights { hold(grams, on: scale) }
        return (session, scale)
    }

    private func hold(_ grams: Double, on scale: ScaleManager) {
        for _ in 0..<12 {
            now += 0.1
            scale.onWeight?(grams, now)
        }
    }

    func testBeansWeighedWhileRinsingAreTheDose() {
        let (session, scale) = rinsing([9])
        defer { session.deactivate() }
        XCTAssertEqual(session.weighingDose, 9)
        hold(15.1, on: scale)
        // Cup off, brewer on and zeroed: the dose stays.
        hold(-80, on: scale)
        XCTAssertEqual(session.weighingDose ?? 0, 15.1, accuracy: 0.001)
        hold(400, on: scale)
        session.tare()
        hold(0, on: scale)
        XCTAssertEqual(session.weighingDose ?? 0, 15.1, accuracy: 0.001)
        // The step for the beans still comes: it may have been rinse water. Without another weight the dose stays.
        session.rinseDone()
        XCTAssertEqual(session.phase, .dosing)
        XCTAssertEqual(session.weighingDose ?? 0, 15.1, accuracy: 0.001)
        session.ready()
        XCTAssertEqual(session.dose, 15.1, accuracy: 0.001)
        XCTAssertNil(session.weighingDose)
    }

    func testTheTileFollowsTheBeansWhileWeighing() {
        let (session, scale) = rinsing([15.3])
        defer { session.deactivate() }
        session.rinseDone()
        hold(0, on: scale)
        hold(9, on: scale)
        XCTAssertEqual(session.weighingDose, 9)
        hold(17, on: scale)
        XCTAssertEqual(session.weighingDose, 17)
        session.ready()
        XCTAssertEqual(session.dose, 17, accuracy: 0.001)
    }

    func testTheDoseCanBeTakenWithoutWeighing() {
        let recipeFor = { (dose: Double) in RecipeLibrary.blankRecipe().scaled(toDose: dose) }
        for whileRinsing in [true, false] {
            let (session, scale) = rinsing([15])
            defer { session.deactivate() }
            if !whileRinsing { session.rinseDone() }
            session.setDose(18, recipe: recipeFor)
            session.useDoseUnweighed()
            hold(18.4, on: scale)
            XCTAssertNil(session.weighingDose)
            session.rinseDone()
            XCTAssertEqual(session.phase, .preparing)
            session.ready()
            XCTAssertEqual(session.dose, 18)
        }
    }

    func testADoseSetByHandReplacesOneOffTheScaleAgain() {
        let (session, scale) = rinsing([15])
        defer { session.deactivate() }
        session.rinseDone()
        hold(0, on: scale)
        session.setDose(18) { RecipeLibrary.blankRecipe().scaled(toDose: $0) }
        session.ready()
        XCTAssertEqual(session.dose, 18)
    }

    func testOtherWeightsWhileRinsingAreNotTheDose() {
        // The brewer and rinse water, half the beans, and beans added after the dose was reached.
        for weights in [[400], [9], [15, 17]] as [[Double]] {
            let (session, _) = rinsing(weights)
            defer { session.deactivate() }
            session.rinseDone()
            XCTAssertEqual(session.phase, .dosing, "\(weights)")
            XCTAssertEqual(session.dose, 15)
        }
        let (session, _) = rinsing([400])
        defer { session.deactivate() }
        XCTAssertNil(session.weighingDose)
    }

    func testUndoingTheStartKeepsTheDose() {
        let (session, _) = rinsing([15.1])
        defer { session.deactivate() }
        session.rinseDone()
        session.ready()
        session.startManually()
        XCTAssertEqual(session.phase, .brewing)
        XCTAssertTrue(session.justStarted)
        session.undoStart()
        XCTAssertEqual(session.phase, .preparing)
        XCTAssertEqual(session.dose, 15.1, accuracy: 0.001)
        XCTAssertEqual(session.elapsed, 0)
        XCTAssertFalse(session.justStarted)
        XCTAssertTrue(session.samples.isEmpty)
        XCTAssertTrue(session.chart.samples.isEmpty)
        XCTAssertTrue(session.liveActivityState().isWaiting)
        session.ready()
        session.startManually()
        XCTAssertEqual(session.phase, .brewing)
    }

    /// Switched off and on again.
    private func reconnect(_ scale: ScaleManager, _ session: BrewSession) {
        scale.isDemo = false
        XCTAssertFalse(scale.isReady)
        session.tick()
        XCTAssertNil(session.weighingDose)
        scale.isDemo = true
        session.tick()
    }

    func testAScaleThatComesBackWeighsFromZeroAgain() {
        let (session, scale) = rinsing([15.1, 0])
        defer { session.deactivate() }
        reconnect(scale, session)
        XCTAssertEqual(session.weighingDose, 0)
        // The cup, no longer zeroed: it is zeroed again and never counts as beans.
        hold(120, on: scale)
        hold(0, on: scale)
        XCTAssertEqual(session.weighingDose, 0)
        hold(9, on: scale)
        XCTAssertEqual(session.weighingDose, 9)
        session.rinseDone()
        XCTAssertEqual(session.phase, .dosing)
        reconnect(scale, session)
        hold(120, on: scale)
        hold(15.1, on: scale)
        session.ready()
        XCTAssertEqual(session.dose, 15.1, accuracy: 0.001)
    }

    func testZeroingTheCupDropsTheDose() {
        let (session, scale) = rinsing([15])
        defer { session.deactivate() }
        session.tare()
        hold(0, on: scale)
        session.rinseDone()
        XCTAssertEqual(session.phase, .dosing)
    }
}
