import XCTest
@testable import BrewLog

/// Switching the machine off and on: the plug countdown, auto-off, "ready" and the question after steaming.
final class PowerRulesTests: XCTestCase {
    private let t0 = Date(timeIntervalSince1970: 1_000_000)
    private let settings = PowerRules.Settings(plugConfigured: true, plugOffInStandby: true, countdown: 30, autoOff: 0)

    private func input(_ mode: Int?, connected: Bool = true, process: Bool = false,
                       temp: Double? = nil, target: Double? = nil) -> PowerRules.Input {
        PowerRules.Input(connected: connected, mode: mode, processActive: process,
                         temperature: temp, targetTemperature: target)
    }

    private func at(_ seconds: TimeInterval) -> Date { t0.addingTimeInterval(seconds) }

    func testStandbyStartsTheCountdownAndThePlugGoesOffWhenItRunsOut() {
        var rules = PowerRules(now: t0)
        XCTAssertEqual(rules.update(input(1), settings: settings, now: at(0)), [])
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(1)), [])
        XCTAssertEqual(rules.secondsLeft(now: at(1)), 30)
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(30)), [])
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(31)), [.plugOff])
        XCTAssertFalse(rules.countdownRunning)
    }

    func testLeavingStandbyCancelsTheCountdown() {
        var rules = PowerRules(now: t0)
        _ = rules.update(input(1), settings: settings, now: at(0))
        _ = rules.update(input(0), settings: settings, now: at(1))
        XCTAssertEqual(rules.update(input(2), settings: settings, now: at(5)), [])
        XCTAssertFalse(rules.countdownRunning)
        XCTAssertEqual(rules.update(input(2), settings: settings, now: at(60)), [])
    }

    func testARunningProcessNeverLetsThePlugGoOff() {
        var rules = PowerRules(now: t0)
        rules.switchOff(settings: settings, now: at(0))
        XCTAssertTrue(rules.countdownRunning)
        XCTAssertEqual(rules.update(input(1, process: true), settings: settings, now: at(10)), [])
        XCTAssertFalse(rules.countdownRunning)
        XCTAssertEqual(rules.update(input(1), settings: settings, now: at(40)), [])
    }

    func testSwitchOffKeepsCountingWhileTheMachineStillReportsBrew() {
        var rules = PowerRules(now: t0)
        _ = rules.update(input(1), settings: settings, now: at(0))
        rules.switchOff(settings: settings, now: at(1))
        XCTAssertEqual(rules.update(input(1), settings: settings, now: at(2)), [])
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(3)), [])
        XCTAssertEqual(rules.secondsLeft(now: at(3)), 28)
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(31)), [.plugOff])
    }

    func testNoPlugOrSettingOffMeansNoCountdown() {
        var noPlug = PowerRules(now: t0)
        var s = settings
        s.plugConfigured = false
        _ = noPlug.update(input(1), settings: s, now: at(0))
        _ = noPlug.update(input(0), settings: s, now: at(1))
        XCTAssertFalse(noPlug.countdownRunning)

        var off = PowerRules(now: t0)
        s = settings
        s.plugOffInStandby = false
        _ = off.update(input(1), settings: s, now: at(0))
        _ = off.update(input(0), settings: s, now: at(1))
        XCTAssertFalse(off.countdownRunning)
    }

    func testTheFirstReadingInStandbyDoesNotSwitchThePlugOff() {
        // Opening the app while the machine already idles in standby isn't a change to standby.
        var rules = PowerRules(now: t0)
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(0)), [])
        XCTAssertFalse(rules.countdownRunning)
    }

    func testCancel() {
        var rules = PowerRules(now: t0)
        rules.switchOff(settings: settings, now: at(0))
        rules.cancelCountdown()
        XCTAssertEqual(rules.update(input(0), settings: settings, now: at(40)), [])
    }

    func testAutoOffAfterIdlingAndRestartedByActivity() {
        var s = settings
        s.autoOff = 15 * 60
        var rules = PowerRules(now: t0)
        _ = rules.update(input(1), settings: s, now: at(0))
        _ = rules.update(input(1, process: true), settings: s, now: at(600))
        XCTAssertEqual(rules.update(input(1), settings: s, now: at(600 + 899)), [])
        XCTAssertEqual(rules.update(input(1), settings: s, now: at(600 + 900)), [.standby])
        XCTAssertEqual(rules.update(input(1), settings: s, now: at(600 + 901)), [])
    }

    func testSwitchOnSetsBrewAndReportsReadyNearTheTarget() {
        var rules = PowerRules(now: t0)
        rules.switchOn(now: at(0))
        XCTAssertEqual(rules.update(input(nil, connected: false), settings: settings, now: at(5)), [])
        XCTAssertEqual(rules.update(input(0, temp: 25, target: 93), settings: settings, now: at(20)), [.setBrew])
        XCTAssertEqual(rules.update(input(0, temp: 26, target: 93), settings: settings, now: at(21)), [])
        XCTAssertEqual(rules.update(input(1, temp: 90, target: 93), settings: settings, now: at(200)), [])
        XCTAssertEqual(rules.update(input(1, temp: 91, target: 93), settings: settings, now: at(260)), [.ready])
        XCTAssertFalse(rules.waitingForReady)
    }

    func testAFailedSwitchOnStopsWaitingForTheMachine() {
        var rules = PowerRules(now: t0)
        rules.switchOn(now: t0)
        XCTAssertTrue(rules.waitingForReady)
        rules.cancelSwitchOn()
        XCTAssertFalse(rules.waitingForReady)
    }

    func testAsksToSwitchOffOnceWhenSteamingIsDone() {
        var rules = PowerRules(now: t0)
        _ = rules.update(input(1), settings: settings, now: at(0))
        rules.steamChosen()
        _ = rules.update(input(2), settings: settings, now: at(1))
        XCTAssertEqual(rules.update(input(1), settings: settings, now: at(120)), [.askSwitchOff])
        _ = rules.update(input(2), settings: settings, now: at(130))
        XCTAssertEqual(rules.update(input(1), settings: settings, now: at(200)), [])
    }

    func testTheClosedSteamValveIsReportedAndBackToBrewDoesNotAskAgain() {
        var rules = PowerRules(now: t0)
        _ = rules.update(input(1), settings: settings, now: at(0))
        rules.steamChosen()
        var actions: [PowerRules.Action] = []
        for (i, r) in SteamCurve.milk.enumerated() {
            var steam = input(2, temp: r.temperature, target: 150)
            steam.pressure = r.pressure
            actions += rules.update(steam, settings: settings, now: at(Double(i + 1)))
        }
        XCTAssertEqual(actions, [.steamed])
        XCTAssertEqual(rules.update(input(1), settings: settings, now: at(500)), [])
    }

    func testTheSameCurveInBrewModeIsNoSteaming() {
        var rules = PowerRules(now: t0)
        for (i, r) in SteamCurve.milk.enumerated() {
            var brew = input(1, temp: r.temperature, target: 150)
            brew.pressure = r.pressure
            XCTAssertEqual(rules.update(brew, settings: settings, now: at(Double(i))), [])
        }
    }
}

/// Made-up boiler readings, one a second, between the given points (seconds, bar, °C).
enum SteamCurve {
    struct Reading { var pressure, temperature: Double }

    static func make(_ points: [(t: Int, bar: Double, celsius: Double)]) -> [Reading] {
        zip(points, points.dropFirst()).flatMap { a, b in
            (a.t..<b.t).map { t in
                let x = Double(t - a.t) / Double(b.t - a.t)
                // The sensors aren't perfectly calm.
                let noise = t % 2 == 0 ? 0.05 : -0.05
                return Reading(pressure: a.bar + (b.bar - a.bar) * x + noise,
                               temperature: a.celsius + (b.celsius - a.celsius) * x + noise)
            }
        }
    }

    /// Hot at 0 s, valve open from 10 to 40 s, then closed.
    static let milk = make([(0, 3.5, 148), (10, 3.5, 148), (20, 2.0, 140), (40, 1.6, 134), (60, 3.0, 144), (70, 3.4, 147)])
}

/// When steaming counts as done: `SteamWatch`.
final class SteamWatchTests: XCTestCase {
    private let t0 = Date(timeIntervalSince1970: 1_000_000)

    /// The seconds at which steaming was reported as done.
    private func done(_ readings: [SteamCurve.Reading]) -> [Int] {
        var watch = SteamWatch()
        return readings.enumerated().compactMap { i, r in
            watch.update(pressure: r.pressure, temperature: r.temperature, now: t0.addingTimeInterval(Double(i))) ? i : nil
        }
    }

    func testDoneOnceSoonAfterTheValveCloses() throws {
        let times = done(SteamCurve.milk)
        XCTAssertEqual(times.count, 1)
        let time = try XCTUnwrap(times.first)
        XCTAssertGreaterThan(time, 40)
        XCTAssertLessThanOrEqual(time, 55)
    }

    func testClearingTheWandIsNoSteaming() {
        XCTAssertEqual(done(SteamCurve.make([(0, 3.5, 148), (10, 3.5, 148), (14, 2.5, 145), (24, 3.5, 148), (60, 3.5, 148)])), [])
    }

    func testClearingTheWandFirstDoesNotHideTheSteaming() {
        XCTAssertEqual(done(SteamCurve.make([(0, 3.5, 148), (10, 3.5, 148), (14, 2.5, 145), (24, 3.5, 148), (40, 3.5, 148),
                                            (50, 2.0, 140), (70, 1.6, 134), (90, 3.0, 144), (100, 3.4, 147)])).count, 1)
    }

    func testHeatingUpAfterTheShotIsNoSteaming() {
        // What is left of the shot's pressure goes, the boiler dips, then heats and builds up steam.
        XCTAssertEqual(done(SteamCurve.make([(0, 7, 92), (3, 1, 91), (20, 0.2, 90), (60, 0.8, 118), (120, 3.5, 148), (180, 3.5, 148)])), [])
    }

    func testAClosedBoilerCoolingAfterOvershootingIsNoSteaming() {
        XCTAssertEqual(done(SteamCurve.make([(0, 4.2, 153), (90, 3.2, 146), (120, 3.9, 151), (210, 3.2, 146), (240, 3.9, 151)])), [])
    }

    func testOpeningTheValveLessForAMomentGoesOn() {
        // Up a little for 3 s in the middle, then on to the end.
        XCTAssertEqual(done(SteamCurve.make([(0, 3.5, 148), (10, 3.5, 148), (20, 2.0, 140), (30, 1.8, 138), (32, 2.6, 138),
                                            (34, 1.8, 137), (45, 1.6, 134), (65, 3.0, 144), (75, 3.4, 147)])).count, 1)
    }

    func testPressureAloneIsNotEnough() {
        XCTAssertEqual(done(SteamCurve.make([(0, 3.5, 148), (10, 3.5, 148), (20, 2.0, 148), (40, 1.6, 148), (60, 3.0, 148), (70, 3.4, 148)])), [])
    }

    func testTheSecondPitcherCountsAgain() {
        XCTAssertEqual(done(SteamCurve.milk + SteamCurve.milk).count, 2)
    }

    func testAPauseWithoutReadingsStartsOver() {
        var watch = SteamWatch()
        for (i, r) in SteamCurve.milk.prefix(35).enumerated() {
            _ = watch.update(pressure: r.pressure, temperature: r.temperature, now: t0.addingTimeInterval(Double(i)))
        }
        XCTAssertTrue(watch.valveOpen)
        XCTAssertFalse(watch.update(pressure: 3.4, temperature: 147, now: t0.addingTimeInterval(600)))
        XCTAssertFalse(watch.valveOpen)
    }
}

/// Settings → Power & smart plug → After steaming: asks until "Switch off" was the answer twice in a row.
final class AfterSteamingTests: XCTestCase {
    override func setUp() {
        restoreSettings(SettingsKey.powerAfterSteaming, SettingsKey.powerSteamAnswers)
        UserDefaults.standard.removeObject(forKey: SettingsKey.powerAfterSteaming)
        UserDefaults.standard.removeObject(forKey: SettingsKey.powerSteamAnswers)
    }

    func testTwiceSwitchOffMakesItTheRule() {
        XCTAssertFalse(AfterSteaming.learnsNext)
        AfterSteaming.answered(switchOff: true)
        XCTAssertEqual(AfterSteaming.current, .ask)
        XCTAssertTrue(AfterSteaming.learnsNext)
        AfterSteaming.answered(switchOff: true)
        XCTAssertEqual(AfterSteaming.current, .switchOff)
    }

    func testNotNowStartsTheCountAgain() {
        AfterSteaming.answered(switchOff: true)
        AfterSteaming.answered(switchOff: false)
        AfterSteaming.answered(switchOff: true)
        XCTAssertEqual(AfterSteaming.current, .ask)
    }

    func testAskingAgainAsksTwiceAgain() {
        AfterSteaming.answered(switchOff: true)
        AfterSteaming.answered(switchOff: true)
        UserDefaults.standard.set(AfterSteaming.ask.rawValue, forKey: SettingsKey.powerAfterSteaming)
        XCTAssertFalse(AfterSteaming.learnsNext)
    }
}

/// The Shortcuts callback: a missing shortcut comes back as brewlog://resume?failed=…&errorMessage=…
final class ShortcutPlugTests: XCTestCase {
    func testTheErrorCallbackNamesTheShortcut() throws {
        let url = try XCTUnwrap(ShortcutPlug.url(name: "Machine on"))
        let items = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        let error = try XCTUnwrap(items.first { $0.name == "x-error" }?.value)
        XCTAssertEqual(items.first { $0.name == "x-success" }?.value, "brewlog://resume")

        // Shortcuts appends errorMessage to the x-error URL.
        let callback = try XCTUnwrap(URL(string: error + "&errorMessage=Not%20found"))
        let failure = try XCTUnwrap(ShortcutPlug.failure(in: callback))
        XCTAssertEqual(failure.name, "Machine on")
        XCTAssertEqual(failure.message, "Not found")
        XCTAssertEqual(AppLink(url: callback), .resume)
    }

    func testTheSuccessCallbackSaysWhatThePlugWasSwitchedTo() throws {
        let url = try XCTUnwrap(ShortcutPlug.url(name: "Machine off", done: .off))
        let items = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        let success = try XCTUnwrap(URL(string: try XCTUnwrap(items.first { $0.name == "x-success" }?.value)))
        XCTAssertEqual(ShortcutPlug.success(in: success), .off)
        XCTAssertNil(ShortcutPlug.failure(in: success))
        XCTAssertNil(ShortcutPlug.success(in: try XCTUnwrap(URL(string: "brewlog://resume"))))
    }
}
