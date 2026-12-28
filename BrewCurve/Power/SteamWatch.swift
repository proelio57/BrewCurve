import Foundation

/// Notices when steaming is done, from the boiler's pressure and temperature: both fall while the steam valve is
/// open and rise again once it is closed. Pure (no timers, no I/O); `PowerRules` feeds it about once a second while
/// the machine is in steam mode.
struct SteamWatch {
    /// Below this the boiler has no steam yet. After a shot the leftover pressure falls and then builds up again
    /// while the boiler heats, which would look just like steaming.
    static let steamTemperature = 115.0
    /// The valve is open when the pressure falls this much (bar) within `window`. A closed boiler that overshot its
    /// target cools down far slower.
    static let pressureDrop = 0.5
    static let window: TimeInterval = 20
    /// The boiler also has to lose this much (°C) while the valve is open, and get some of it back afterwards.
    static let temperatureDrop = 1.0
    static let temperatureRise = 0.3
    /// Shorter is clearing the wand, not steaming milk.
    static let shortest: TimeInterval = 10
    /// The valve is closed when the pressure is back up by this much (bar), and by this share of what it lost…
    static let pressureRise = 0.4
    static let pressureRiseShare = 0.3
    /// …for this long.
    static let settle: TimeInterval = 5
    /// Within this much (bar) of the lowest pressure the valve still counts as open.
    static let lowBand = 0.2
    /// After this long without a reading (or without an end) it starts over.
    static let longestGap: TimeInterval = 5
    static let longest: TimeInterval = 600

    private struct Reading {
        var time: Date
        var pressure: Double
        var temperature: Double
    }

    private struct Steaming {
        var start: Date
        var highPressure: Double
        var highTemperature: Double
        var lowPressure: Double
        var lowTemperature: Double
        var lowUntil: Date
        var risingSince: Date?
    }

    private var recent: [Reading] = []
    private var steaming: Steaming?
    private var lastReading: Date?

    /// The steam valve is open.
    var valveOpen: Bool { steaming != nil }

    mutating func reset() { self = SteamWatch() }

    /// Returns true once when the valve was closed after steaming.
    mutating func update(pressure: Double, temperature: Double, now: Date) -> Bool {
        if let lastReading, now.timeIntervalSince(lastReading) > Self.longestGap { reset() }
        lastReading = now

        guard var current = steaming else {
            if temperature >= Self.steamTemperature {
                recent.append(Reading(time: now, pressure: pressure, temperature: temperature))
            }
            recent.removeAll { now.timeIntervalSince($0.time) > Self.window }
            // The latest of the highest readings: the moment before the valve opened.
            guard let top = recent.reduce(nil as Reading?, { best, next in
                guard let best else { return next }
                return next.pressure >= best.pressure ? next : best
            }), top.pressure - pressure >= Self.pressureDrop else { return false }
            steaming = Steaming(start: top.time, highPressure: top.pressure,
                                highTemperature: recent.map(\.temperature).max() ?? temperature,
                                lowPressure: pressure, lowTemperature: temperature, lowUntil: now)
            return false
        }

        current.lowPressure = min(current.lowPressure, pressure)
        current.lowTemperature = min(current.lowTemperature, temperature)
        if pressure <= current.lowPressure + Self.lowBand { current.lowUntil = now }

        let rise = max(Self.pressureRise, Self.pressureRiseShare * (current.highPressure - current.lowPressure))
        if pressure >= current.lowPressure + rise {
            let since = current.risingSince ?? now
            current.risingSince = since
            if now.timeIntervalSince(since) >= Self.settle {
                if current.lowUntil.timeIntervalSince(current.start) < Self.shortest {
                    reset()
                    return false
                }
                if current.highTemperature - current.lowTemperature >= Self.temperatureDrop,
                   temperature >= current.lowTemperature + Self.temperatureRise {
                    reset()
                    return true
                }
            }
        } else {
            current.risingSince = nil
        }
        if now.timeIntervalSince(current.start) > Self.longest {
            reset()
            return false
        }
        steaming = current
        return false
    }
}
