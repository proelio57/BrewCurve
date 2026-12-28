import SwiftUI

/// A copper milk pitcher, cut open: it fills with the milk on the scale and is full at the target. The weight stands
/// inside. The outline turns green at the target.
struct MilkPitcherView: View {
    /// 0 = empty, 1 = at the target.
    let level: Double
    let weight: String
    let reached: Bool
    let label: String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let copper = Color(red: 0.57, green: 0.33, blue: 0.25)
    private static let copperShade = Color(red: 0.40, green: 0.22, blue: 0.16)
    private static let copperEdge = Color(red: 0.76, green: 0.49, blue: 0.38)
    private static let milkColor = Color(red: 0.98, green: 0.96, blue: 0.92)

    var body: some View {
        GeometryReader { geometry in
            let scale = geometry.size.width / PitcherShape.size.width
            let outline = reached ? Color.green : Self.copperEdge
            ZStack {
                PitcherHandle().stroke(outline, style: StrokeStyle(lineWidth: 9 * scale, lineCap: .round, lineJoin: .round))
                PitcherShape().fill(LinearGradient(colors: [Self.copperShade, Self.copper, Self.copperShade],
                                                   startPoint: .leading, endPoint: .trailing))
                number(.white, scale)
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
            .font(.system(size: 42 * scale, weight: .bold, design: .rounded))
            .monospacedDigit()
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            .foregroundStyle(color)
            .frame(width: 122 * scale)
            // The middle of the body, without spout and handle.
            .position(x: 131 * scale, y: 114 * scale)
    }
}

/// The body with the spout on the right. The rim rises towards the spout.
private struct PitcherShape: Shape {
    static let size = CGSize(width: 230, height: 200)

    func path(in rect: CGRect) -> Path {
        func p(_ x: Double, _ y: Double) -> CGPoint { pitcherPoint(x, y, in: rect) }
        var path = Path()
        path.move(to: p(73, 22))
        path.addLine(to: p(188, 11))
        // The rounded lip of the spout.
        path.addCurve(to: p(202, 7), control1: p(193, 10.5), control2: p(198, 9))
        path.addCurve(to: p(207, 14), control1: p(207, 5), control2: p(209, 9))
        path.addCurve(to: p(195, 68), control1: p(202, 28), control2: p(196, 46))
        path.addLine(to: p(198, 176))
        path.addCurve(to: p(184, 190), control1: p(198, 185), control2: p(193, 190))
        path.addLine(to: p(78, 190))
        path.addCurve(to: p(65, 176), control1: p(69, 190), control2: p(64, 185))
        path.closeSubpath()
        return path
    }
}

private struct PitcherHandle: Shape {
    func path(in rect: CGRect) -> Path {
        func p(_ x: Double, _ y: Double) -> CGPoint { pitcherPoint(x, y, in: rect) }
        var path = Path()
        path.move(to: p(71, 32))
        path.addLine(to: p(30, 32))
        path.addCurve(to: p(15, 48), control1: p(20, 32), control2: p(14, 38))
        path.addLine(to: p(20, 108))
        path.addCurve(to: p(30, 126), control1: p(21, 116), control2: p(24, 121))
        path.addLine(to: p(65, 160))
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
        let surface = 190 - 158 * min(level, 1)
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
