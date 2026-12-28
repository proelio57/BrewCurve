import SwiftUI

/// A steel milk pitcher, cut open: it fills with the milk on the scale and is full at the target. The weight stands
/// inside. The outline turns green at the target.
struct MilkPitcherView: View {
    /// 0 = empty, 1 = at the target.
    let level: Double
    let weight: String
    let reached: Bool
    let label: String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let milkColor = Color(red: 0.98, green: 0.96, blue: 0.92)

    var body: some View {
        GeometryReader { geometry in
            let scale = geometry.size.width / PitcherShape.size.width
            let outline = reached ? Color.green : Color(.systemGray)
            ZStack {
                PitcherHandle().stroke(outline, style: StrokeStyle(lineWidth: 11 * scale, lineCap: .round))
                PitcherShape().fill(LinearGradient(colors: [Color(.systemGray3), Color(.systemGray4), Color(.systemGray3)],
                                                   startPoint: .leading, endPoint: .trailing))
                number(.primary, scale)
                // The milk covers the lower part of the number, the same number in black stands on top of it.
                milk.foregroundStyle(Self.milkColor).clipShape(PitcherShape())
                number(.black, scale).mask { milk }
                PitcherShape().stroke(outline, style: StrokeStyle(lineWidth: 4 * scale, lineJoin: .round))
            }
        }
        .aspectRatio(PitcherShape.size, contentMode: .fit)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
        .accessibilityValue(weight)
    }

    /// Only the milk moves smoothly: the number changes at once, without fading.
    private var milk: some View {
        MilkShape(level: level).animation(reduceMotion ? nil : .easeOut(duration: 0.3), value: level)
    }

    private func number(_ color: Color, _ scale: Double) -> some View {
        Text(weight)
            .font(.system(size: 46 * scale, weight: .bold, design: .rounded))
            .monospacedDigit()
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            .foregroundStyle(color)
            .frame(width: 144 * scale)
            // The middle of the body, without spout and handle.
            .position(x: 110 * scale, y: 114 * scale)
    }
}

/// The body with the spout on the left.
private struct PitcherShape: Shape {
    static let size = CGSize(width: 230, height: 200)

    func path(in rect: CGRect) -> Path {
        func p(_ x: Double, _ y: Double) -> CGPoint { pitcherPoint(x, y, in: rect) }
        var path = Path()
        path.move(to: p(36, 21))
        path.addCurve(to: p(64, 28), control1: p(44, 26), control2: p(53, 28))
        path.addLine(to: p(172, 28))
        path.addCurve(to: p(182, 88), control1: p(170, 52), control2: p(174, 66))
        path.addCurve(to: p(194, 164), control1: p(190, 110), control2: p(194, 134))
        path.addCurve(to: p(170, 190), control1: p(194, 182), control2: p(186, 190))
        path.addLine(to: p(50, 190))
        path.addCurve(to: p(26, 164), control1: p(34, 190), control2: p(26, 182))
        path.addCurve(to: p(38, 92), control1: p(26, 134), control2: p(32, 112))
        path.addCurve(to: p(28, 33), control1: p(43, 72), control2: p(39, 50))
        // The rounded lip of the spout.
        path.addCurve(to: p(36, 21), control1: p(20, 25), control2: p(26, 14))
        path.closeSubpath()
        return path
    }
}

private struct PitcherHandle: Shape {
    func path(in rect: CGRect) -> Path {
        func p(_ x: Double, _ y: Double) -> CGPoint { pitcherPoint(x, y, in: rect) }
        var path = Path()
        path.move(to: p(174, 50))
        path.addCurve(to: p(222, 82), control1: p(206, 40), control2: p(226, 52))
        path.addCurve(to: p(190, 142), control1: p(219, 110), control2: p(208, 132))
        return path
    }
}

/// The milk from the bottom up to just below the rim. The surface ripples as it rises and rests with the weight.
private struct MilkShape: Shape {
    var level: Double

    var animatableData: Double {
        get { level }
        set { level = newValue }
    }

    func path(in rect: CGRect) -> Path {
        guard level > 0.005 else { return Path() }
        let surface = 190 - 152 * min(level, 1)
        var path = Path()
        path.move(to: pitcherPoint(0, 200, in: rect))
        for x in stride(from: 0.0, through: 232, by: 4) {
            path.addLine(to: pitcherPoint(x, surface + sin(x / 16 + level * 40) * 1.5, in: rect))
        }
        path.addLine(to: pitcherPoint(232, 200, in: rect))
        path.closeSubpath()
        return path
    }
}

/// From the drawing's 230 × 200 to the view's size.
private func pitcherPoint(_ x: CGFloat, _ y: CGFloat, in rect: CGRect) -> CGPoint {
    CGPoint(x: rect.minX + x / PitcherShape.size.width * rect.width,
            y: rect.minY + y / PitcherShape.size.height * rect.height)
}
