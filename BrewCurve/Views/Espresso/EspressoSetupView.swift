import SwiftUI

/// Dose, yield and ratio for espresso, a section of the shot card. The machine's temperature and pressure are on
/// the machine card above; without a connected machine the brew temperature is set here.
struct EspressoSetupView: View {
    @Environment(BrewSetup.self) private var setup
    @Environment(MachineManager.self) private var machine

    /// The machine's target temperature when it is connected and plausible.
    static func machineTemperature(_ machine: MachineManager) -> Double? {
        guard machine.isConnected, let target = machine.status.targetTemperature, (70...105).contains(target) else { return nil }
        return target
    }

    var body: some View {
        @Bindable var setup = setup
        let recipe = setup.scaledRecipe
        return VStack(spacing: 12) {
            AmountStepper(title: tr("Dose"), symbol: "circle.grid.3x3.fill", text: setup.dose.grams1, value: $setup.dose,
                          range: 5...30, step: 0.5)
            YieldStepper(recipe: recipe) { setup.setYield($0, forDose: setup.dose) }
            if !machine.isConnected {
                AmountStepper(title: tr("Temperature"), symbol: "thermometer.medium", text: "\(Int(setup.waterTemp)) °C",
                              value: $setup.waterTemp, range: 70...100, step: 1)
            }
        }
    }
}

/// The yield with its ratio.
struct YieldStepper: View {
    let recipe: Recipe
    let onChange: (Double) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            AmountStepper(title: tr("Yield"), symbol: "drop.fill", text: recipe.water.grams,
                          value: Binding { recipe.water } set: { onChange($0) }, range: 5...200, step: 1)
            Text("\(tr("Ratio")) \(recipe.ratioText)")
                .font(.caption)
                .foregroundStyle(.secondary)
                .monospacedDigit()
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
    }
}

/// Milk drink or plain espresso, a section of the shot card: after the shot the machine switches to steam and
/// BrewCurve weighs the milk.
struct MilkDrinkRow: View {
    @Environment(BrewSetup.self) private var setup

    var body: some View {
        VStack(spacing: 10) {
            Toggle(isOn: Binding(get: { setup.milk > 0 }, set: { setup.switchMilk(on: $0) })) {
                HStack(spacing: 10) {
                    IconTile(symbol: "drop.halffull")
                    Text(tr("Milk drink"))
                }
            }
            if setup.milk > 0 {
                AmountStepper(title: tr("Milk"), symbol: "scalemass", text: setup.milk.grams,
                              value: Binding(get: { setup.milk }, set: { setup.setMilkByHand($0) }),
                              range: 20...500, step: 10)
            }
        }
    }
}
