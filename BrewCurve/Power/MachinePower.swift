import Foundation
import Observation
import UIKit
import UserNotifications

/// Switching the espresso machine off and on: standby on the machine, then its smart plug after a countdown;
/// auto-off after idling; switching on and saying when it's hot. The rules live in `PowerRules`; this class
/// feeds them the machine's state once a second and carries out what they return.
///
/// Only while BrewCurve runs: iOS suspends the app in the background, so a machine that goes to standby on its own
/// while the phone is locked keeps its power until BrewCurve is opened again. Steaming is the exception: for up to
/// `steamAwake` BrewCurve stays awake, to notice when it is done.
@Observable
final class MachinePower {
    static let shared = MachinePower()

    /// Seconds until the plug goes off; nil when no countdown runs.
    private(set) var secondsLeft: Int?
    /// "Switch on" was tapped and the machine isn't hot yet.
    private(set) var starting = false
    /// "GaggiMate is ready", shown for a moment after switching on.
    private(set) var readyMessage: String?
    /// Steaming is done: ask once whether to switch off.
    var askSwitchOff = false
    /// The live and rating screens cover the tabs, so they show that question themselves.
    var brewScreenOpen = false
    /// A plug shortcut failed (e.g. it doesn't exist): shown as an alert.
    var shortcutError: String?
    /// The plug as BrewCurve last knew it: switched by a shortcut that ran, or on because the machine answers.
    /// nil until either is known.
    private(set) var plugOn: Bool? = UserDefaults.standard.object(forKey: "power.plugOn") as? Bool {
        didSet { UserDefaults.standard.set(plugOn, forKey: "power.plugOn") }
    }
    /// After the plug went off the machine still looks connected for a moment: don't read that as "on".
    @ObservationIgnored private var plugOffAt: Date?

    /// What the power button shows (and does): the plug's state when there is a plug, otherwise the machine's.
    enum ButtonState: Equatable { case off, starting, heating, on }

    var buttonState: ButtonState? {
        guard isAvailable else { return nil }
        if starting { return machine.isConnected ? .heating : .starting }
        if plug != nil { return plugOn == true || machine.isConnected ? .on : .off }
        if machineIsOn { return .on }
        return machine.isConnected ? .off : nil
    }

    @ObservationIgnored private let machine: MachineManager
    @ObservationIgnored private var rules = PowerRules(now: Date())
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var readyClear: DispatchWorkItem?
    /// When the machine went to steam mode; nil in any other mode.
    @ObservationIgnored private var steamSince: Date?
    /// "Switch off" waits for the machine: after a pause in the background the connection has to come back first.
    @ObservationIgnored private var offUntil: Date?
    @ObservationIgnored private var offSent: Date?
    @ObservationIgnored private var offTask = UIBackgroundTaskIdentifier.invalid
    /// The plug's turn came while BrewCurve was in the background, where it can't open the Shortcuts app.
    @ObservationIgnored private var plugDue: Date?

    /// How long BrewCurve stays awake in the background for steaming.
    static let steamAwake: TimeInterval = 15 * 60
    /// The notification that asks "Done steaming?", and its buttons.
    static let steamNotice = "machine.steamed"
    private static let steamNoticeOff = "machine.steamed.off"
    private static let steamNoticeKeep = "machine.steamed.keep"

    init(machine: MachineManager = .shared) {
        self.machine = machine
    }

    /// Machines BrewCurve can put into standby and whose plug it switches.
    var isAvailable: Bool { [.gaggimate, .demo].contains(machine.kind) }

    var plug: SmartPlug? { ShortcutPlug.configured }

    /// The machine is on (connected and not in standby).
    var machineIsOn: Bool {
        machine.isConnected && (machine.status.mode ?? 0) != MachineMode.standby.rawValue
    }

    /// "Switch on" makes sense: the machine is in standby, or unreachable and a plug can switch it on.
    /// Unreachable counts as off: that's how it looks once the plug cut the power.
    var canSwitchOn: Bool { isAvailable && !machineIsOn && (machine.isConnected || plug != nil) }

    var canSwitchOff: Bool { isAvailable && machineIsOn }

    var settings: PowerRules.Settings {
        let d = UserDefaults.standard
        return PowerRules.Settings(plugConfigured: plug != nil,
                                   plugOffInStandby: d.bool(forKey: SettingsKey.powerPlugOffInStandby),
                                   countdown: max(0, d.double(forKey: SettingsKey.powerCountdown)),
                                   autoOff: max(0, d.double(forKey: SettingsKey.powerAutoOff)))
    }

    /// Call once at launch.
    func start() {
        guard timer == nil else { return }
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.tick() }
    }

    func tick(now: Date = Date()) {
        guard isAvailable else {
            if secondsLeft != nil { rules.cancelCountdown(); secondsLeft = nil }
            followSteaming(mode: nil, now: now)
            return
        }
        // A countdown that ran out long ago (BrewCurve was in the background) is dropped: switching the plug off
        // hours later, on opening the app, would be a surprise.
        if let end = rules.countdownEnd, now.timeIntervalSince(end) > 120 { rules.cancelCountdown() }
        let status = machine.status
        let input = PowerRules.Input(connected: machine.isConnected, mode: status.mode,
                                     processActive: status.processActive,
                                     temperature: status.temperature, targetTemperature: status.targetTemperature,
                                     pressure: status.hasPressure == false ? nil : status.pressure)
        followSteaming(mode: machine.isConnected ? status.mode : nil, now: now)
        for action in rules.update(input, settings: settings, now: now) { perform(action) }
        sendPendingOff(now: now)
        if let due = plugDue, UIApplication.shared.applicationState == .active {
            plugDue = nil
            if now.timeIntervalSince(due) <= 120, !machineIsOn { plug?.turnOff() }
        }
        let left = rules.secondsLeft(now: now)
        if left != secondsLeft { secondsLeft = left }
        if rules.waitingForReady != starting { starting = rules.waitingForReady }
        // The machine answers, so its plug is on.
        if plug != nil, machine.isConnected, plugOn != true,
           plugOffAt.map({ now.timeIntervalSince($0) > 30 }) ?? true {
            plugOn = true
        }
    }

    /// A plug shortcut ran (x-success).
    func plugSwitched(on: Bool) {
        plugOn = on
        plugOffAt = on ? nil : Date()
        if !on { rules.cancelSwitchOn(); starting = false }
    }

    /// The power button: switch on from Off, otherwise off.
    func pressButton() {
        switch buttonState {
        case .off: switchOn()
        case .on, .starting, .heating: switchOff()
        case nil: break
        }
    }

    /// Standby now, the plug after the countdown.
    func switchOff() {
        rules.cancelSwitchOn()
        starting = false
        if machineIsOn {
            machine.setMode(.standby)
            rules.switchOff(settings: settings, now: Date())
        } else if let plug {
            // Already in standby, offline or still starting: nothing to wait for, the plug goes off now.
            rules.cancelCountdown()
            plug.turnOff()
        } else if machine.isConnected {
            machine.setMode(.standby)
        }
        tick()
    }

    /// The plug on (if there is one), then brew mode, then "ready" when it's hot.
    func switchOn() {
        endPendingOff()
        plugDue = nil
        rules.switchOn(now: Date())
        if machine.isConnected, (machine.status.mode ?? 0) == MachineMode.standby.rawValue {
            machine.setMode(.brew)
        } else if !machine.isConnected {
            plug?.turnOn()
        }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
        tick()
    }

    /// Shortcuts came back through x-error.
    func shortcutFailed(name: String, message: String?) {
        let failed = tr("The shortcut \"{name}\" didn't run.", ["name": name])
        let reason = message.map { " " + tr("Shortcuts says: {message}", ["message": $0]) } ?? ""
        shortcutError = "\(failed)\(reason) " + tr("Create a shortcut with exactly this name in the Shortcuts app, or enter the name of yours in Settings → Power & smart plug.")
        // Nothing was switched: the button goes back from "Starting" to Off.
        rules.cancelSwitchOn()
        starting = false
    }

    func cancelCountdown() {
        rules.cancelCountdown()
        secondsLeft = nil
    }

    /// The user chose steam after the shot: ask about switching off once steaming is done.
    func steamChosen() { rules.steamChosen() }

    private func perform(_ action: PowerRules.Action) {
        switch action {
        case .plugOff:
            if UIApplication.shared.applicationState == .background { plugDue = Date() } else { plug?.turnOff() }
        case .standby:
            machine.setMode(.standby)
        case .setBrew:
            machine.setMode(.brew)
        case .ready:
            announceReady()
        case .askSwitchOff:
            // Back to brew by hand, maybe for another shot: never switched off without asking.
            if AfterSteaming.current != .leaveOn { askAfterSteaming() }
        case .steamed:
            switch AfterSteaming.current {
            case .ask: askAfterSteaming()
            case .switchOff: switchOffWhenConnected()
            case .leaveOn: break
            }
        }
    }

    // MARK: After steaming

    /// The text under "Done steaming?".
    var steamQuestion: String {
        AfterSteaming.learnsNext
            ? tr("Switch off this time too, and from then on the machine goes off by itself after steaming. Settings → Power & smart plug changes that.")
            : tr("Switch the machine off: standby, and the smart plug if you set one up.")
    }

    /// The question in the app or its notification was answered.
    func answerSteaming(switchOff: Bool) {
        askSwitchOff = false
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.steamNotice])
        AfterSteaming.answered(switchOff: switchOff)
        if switchOff { switchOffWhenConnected() }
    }

    func steamNoticeAnswered(action: String) {
        // A tap on the notification itself only opens BrewCurve, which shows the question. One that was already
        // answered in the app is over.
        guard askSwitchOff else { return }
        switch action {
        case Self.steamNoticeOff: answerSteaming(switchOff: true)
        case Self.steamNoticeKeep: answerSteaming(switchOff: false)
        default: break
        }
    }

    /// In the app an alert asks; with the phone locked or in another app, a notification with the same two buttons.
    private func askAfterSteaming() {
        askSwitchOff = true
        guard UIApplication.shared.applicationState != .active else {
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            return
        }
        let center = UNUserNotificationCenter.current()
        // Set each time: the language of the buttons can change while the app runs.
        center.setNotificationCategories([UNNotificationCategory(
            identifier: Self.steamNotice,
            actions: [UNNotificationAction(identifier: Self.steamNoticeOff, title: tr("Switch off")),
                      UNNotificationAction(identifier: Self.steamNoticeKeep, title: tr("Not now"))],
            intentIdentifiers: [])])
        let content = UNMutableNotificationContent()
        content.title = tr("Done steaming?")
        content.body = steamQuestion
        content.sound = .default
        content.categoryIdentifier = Self.steamNotice
        center.add(UNNotificationRequest(identifier: Self.steamNotice, content: content, trigger: nil))
    }

    /// Steam mode: stay awake to notice the end of steaming, and ask once for notifications.
    private func followSteaming(mode: Int?, now: Date) {
        if mode == MachineMode.standby.rawValue, askSwitchOff {
            // It went off some other way: nothing left to ask.
            askSwitchOff = false
            UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.steamNotice])
        }
        if mode == MachineMode.steam.rawValue {
            if steamSince == nil {
                steamSince = now
                if AfterSteaming.current == .ask {
                    UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
                }
            }
        } else if mode != nil || !isAvailable {
            // A lost connection (nil) may come back while still steaming.
            steamSince = nil
        }
        let awake = steamSince.map { now.timeIntervalSince($0) < Self.steamAwake } ?? false
        SoundPlayer.shared.stayAwake(awake && AfterSteaming.current != .leaveOn)
    }

    /// Standby, repeated until the machine reports it (30 s at most).
    private func switchOffWhenConnected() {
        endPendingOff()
        offUntil = Date().addingTimeInterval(30)
        offTask = UIApplication.shared.beginBackgroundTask(withName: "Machine off") { [weak self] in self?.endPendingOff() }
        sendPendingOff(now: Date())
    }

    private func sendPendingOff(now: Date) {
        guard let until = offUntil else { return }
        if now >= until || (machine.isConnected && machine.status.mode == MachineMode.standby.rawValue) {
            endPendingOff()
        } else if machineIsOn, offSent.map({ now.timeIntervalSince($0) >= 4 }) ?? true {
            // First, because `switchOff` ends in `tick`.
            offSent = now
            switchOff()
        }
    }

    private func endPendingOff() {
        offUntil = nil
        offSent = nil
        guard offTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(offTask)
        offTask = .invalid
    }

    private func announceReady() {
        let message = tr("{machine} is ready", ["machine": machine.displayName])
        readyMessage = message
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        readyClear?.cancel()
        let clear = DispatchWorkItem { [weak self] in self?.readyMessage = nil }
        readyClear = clear
        DispatchQueue.main.asyncAfter(deadline: .now() + 6, execute: clear)
        guard UIApplication.shared.applicationState != .active else { return }
        let content = UNMutableNotificationContent()
        content.title = message
        content.body = tr("Heated up to brew temperature.")
        content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "machine.ready", content: content,
                                                                     trigger: nil))
    }
}
