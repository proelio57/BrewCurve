import Foundation

/// What BrewCurve does when steaming is done (Settings → Power & smart plug → After steaming).
enum AfterSteaming: String, CaseIterable, Identifiable {
    /// Ask; after `answersToLearn` times "Switch off" in a row it becomes `switchOff`.
    case ask
    case switchOff
    case leaveOn

    static let answersToLearn = 2

    var id: String { rawValue }

    var title: String {
        switch self {
        case .ask: return tr("Ask")
        case .switchOff: return tr("Switch off")
        case .leaveOn: return tr("Leave it on")
        }
    }

    static var current: AfterSteaming {
        UserDefaults.standard.string(forKey: SettingsKey.powerAfterSteaming).flatMap(AfterSteaming.init) ?? .ask
    }

    /// The next "Switch off" makes it the rule.
    static var learnsNext: Bool {
        current == .ask && UserDefaults.standard.integer(forKey: SettingsKey.powerSteamAnswers) + 1 >= answersToLearn
    }

    /// Remembers the answer to "Done steaming?". "Not now" starts the count again.
    static func answered(switchOff: Bool) {
        guard current == .ask else { return }
        let d = UserDefaults.standard
        if switchOff, learnsNext { d.set(AfterSteaming.switchOff.rawValue, forKey: SettingsKey.powerAfterSteaming) }
        d.set(switchOff && current == .ask ? d.integer(forKey: SettingsKey.powerSteamAnswers) + 1 : 0,
              forKey: SettingsKey.powerSteamAnswers)
    }
}
