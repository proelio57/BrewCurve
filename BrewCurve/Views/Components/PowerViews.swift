import SwiftUI

/// Over every tab: the countdown before the smart plug goes off (with Cancel), and "ready" after switching on.
struct PowerBanner: View {
    let power: MachinePower

    var body: some View {
        Group {
            if let seconds = power.secondsLeft {
                HStack(spacing: 12) {
                    Image(systemName: "powerplug")
                    Text(tr("Plug off in {seconds} s", ["seconds": seconds])).monospacedDigit()
                    Button(tr("Cancel")) { power.cancelCountdown() }
                        .fontWeight(.semibold)
                }
            } else if let message = power.readyMessage {
                Label(message, systemImage: "checkmark.circle.fill")
                    .foregroundStyle(.green)
            }
        }
        .font(.subheadline)
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(.regularMaterial, in: Capsule())
        .shadow(radius: 4, y: 2)
        .padding(.top, 4)
        .opacity(power.secondsLeft != nil || power.readyMessage != nil ? 1 : 0)
        .animation(.easeInOut(duration: 0.2), value: power.secondsLeft != nil || power.readyMessage != nil)
        .accessibilityElement(children: .contain)
    }
}

extension View {
    /// "Done steaming?" with Switch off and Not now. On the tabs and on the brew screens, which cover them.
    func doneSteamingAlert(_ power: MachinePower, isShown: Bool) -> some View {
        alert(tr("Done steaming?"), isPresented: Binding(get: { isShown }, set: { if !$0 { power.askSwitchOff = false } })) {
            Button(tr("Switch off")) { power.answerSteaming(switchOff: true) }
            Button(tr("Not now"), role: .cancel) { power.answerSteaming(switchOff: false) }
        } message: {
            Text(power.steamQuestion)
        }
    }
}

/// Power switch for the machine card. Shows the smart plug's state (or the machine's, without a plug) and switches
/// it the other way: Off (grey) → tap to switch on; Starting/Heating (orange); On (green) → tap to switch off.
struct MachinePowerButton: View {
    let power: MachinePower

    var body: some View {
        switch power.buttonState {
        case .off: button(tr("Off"), tint: .secondary, label: tr("Machine off"), hint: tr("Switches the machine on"))
        case .starting: button(tr("Starting"), tint: .orange, label: tr("Machine starting"), hint: tr("Switches the machine off"))
        case .heating: button(tr("Heating"), tint: .orange, label: tr("Machine heating"), hint: tr("Switches the machine off"))
        case .on: button(tr("On"), tint: .green, label: tr("Machine on"), hint: tr("Switches the machine off"))
        case nil: EmptyView()
        }
    }

    private func button(_ title: String, tint: Color, label: String, hint: String) -> some View {
        Button { power.pressButton() } label: {
            Label(title, systemImage: "power")
        }
        .tint(tint)
        .accessibilityLabel(label)
        .accessibilityHint(hint)
    }
}

/// Flush the group head (GaggiMate, demo): before the shot to bring the group to temperature and clear old coffee,
/// after it to rinse the screen. Tapping again stops a running flush. Large, to hit it with a portafilter in the
/// other hand.
struct FlushButton: View {
    enum Size {
        /// In the machine card's row of small controls.
        case compact
        /// In a card, next to a more important button.
        case large
        /// Large and filled, over scrolling content.
        case prominent
    }

    var size = Size.large

    @Environment(MachineManager.self) private var machine

    var body: some View {
        if machine.canFlush {
            let tint = machine.isFlushing ? Color.orange : Color.accentColor
            if size == .compact {
                Button(action: toggle) { label }
                    .buttonStyle(.bordered)
                    .tint(tint)
                    .accessibilityHint(tr("Runs water through the group head"))
            } else {
                Button(action: toggle) {
                    label
                        .font(.headline)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 18)
                        .background(size == .prominent ? AnyShapeStyle(tint.gradient) : AnyShapeStyle(tint.opacity(0.18)),
                                    in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                        .foregroundStyle(size == .prominent ? Color.white : tint)
                        .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
                .buttonStyle(PressableButtonStyle())
                .accessibilityIdentifier("machine.flush")
                .accessibilityHint(tr("Runs water through the group head"))
            }
        }
    }

    private var label: some View {
        Label(tr(machine.isFlushing ? "Flushing… tap to stop" : "Flush"),
              systemImage: machine.isFlushing ? "stop.circle" : "drop.triangle")
            .frame(maxWidth: .infinity)
    }

    private func toggle() {
        machine.toggleFlush()
        Haptics.tap()
    }
}
