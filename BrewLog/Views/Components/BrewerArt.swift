import SwiftUI

/// The brewer as a small drawing with coffee in it: V60 cone, Switch with its lever, flat bottom or espresso cup.
struct BrewerArt: View {
    let method: BrewMethod
    /// How full the glass is (0…1).
    var level: Double = 0.6
    var size: CGFloat = 56
    /// Fills up from empty when it appears.
    var fills = true
    @State private var shown = 0.0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        BrewerDrawing(method: method, level: fills && !reduceMotion ? shown : level, tint: method.tint)
            .frame(width: size, height: size)
            .onAppear {
                guard fills, shown == 0 else { return }
                withAnimation(.spring(response: 1.1, dampingFraction: 0.62).delay(0.1)) { shown = level }
            }
            .onChange(of: level) { _, new in
                withAnimation(.spring(response: 0.8, dampingFraction: 0.6)) { shown = new }
            }
            .accessibilityHidden(true)
    }
}

/// `BrewerArt` on a tile in the brewer's color.
struct BrewerTile: View {
    let method: BrewMethod
    var level: Double = 0.6
    var size: CGFloat = 58

    var body: some View {
        BrewerArt(method: method, level: level, size: size * 0.8)
            .frame(width: size, height: size)
            .background(
                LinearGradient(colors: [method.tint.opacity(0.32), method.tint.opacity(0.12)], startPoint: .top, endPoint: .bottom),
                in: RoundedRectangle(cornerRadius: size * 0.27, style: .continuous))
    }
}

/// Drawn on a 100 × 100 grid.
private struct BrewerDrawing: View, Animatable {
    let method: BrewMethod
    var level: Double
    let tint: Color

    var animatableData: Double {
        get { level }
        set { level = newValue }
    }

    private static let coffee = Color(red: 0.55, green: 0.33, blue: 0.19)
    private static let crema = Color(red: 0.86, green: 0.62, blue: 0.36)

    var body: some View {
        Canvas { context, size in
            var layer = context
            layer.scaleBy(x: size.width / 100, y: size.height / 100)
            if method.isEspresso { drawCup(layer) } else { drawPourOver(layer) }
        }
    }

    private func polygon(_ points: [(Double, Double)]) -> Path {
        var path = Path()
        for (index, point) in points.enumerated() {
            let target = CGPoint(x: point.0, y: point.1)
            if index == 0 { path.move(to: target) } else { path.addLine(to: target) }
        }
        path.closeSubpath()
        return path
    }

    /// Coffee in a vessel between two heights, with a lighter line on top.
    private func fill(_ context: GraphicsContext, in vessel: Path, top: Double, bottom: Double) {
        var inside = context
        inside.clip(to: vessel)
        let amount = min(max(level, 0), 1.08)
        let surface = bottom - (bottom - top) * amount
        inside.fill(Path(CGRect(x: 0, y: surface, width: 100, height: 100)), with: .color(Self.coffee))
        inside.fill(Path(CGRect(x: 0, y: surface, width: 100, height: 3.5)), with: .color(Self.crema))
    }

    private func drawPourOver(_ context: GraphicsContext) {
        // The dripper.
        let flat = method == .kalita
        let dripper = flat ? polygon([(20, 9), (80, 9), (68, 42), (32, 42)]) : polygon([(17, 9), (83, 9), (58, 44), (42, 44)])
        var handle = Path()
        handle.addArc(center: CGPoint(x: 78, y: 23), radius: 9, startAngle: .degrees(-70), endAngle: .degrees(100), clockwise: false)
        context.stroke(handle, with: .color(tint.opacity(0.75)), style: StrokeStyle(lineWidth: 5, lineCap: .round))
        context.fill(dripper, with: .color(tint))
        // Its ribs.
        var ribs = Path()
        let lines: [(Double, Double)] = flat ? [(36, 41), (50, 50), (64, 59)] : [(34, 45), (50, 50), (66, 55)]
        for line in lines {
            ribs.move(to: CGPoint(x: line.0, y: 15))
            ribs.addLine(to: CGPoint(x: line.1, y: 37))
        }
        context.stroke(ribs, with: .color(.white.opacity(0.45)), style: StrokeStyle(lineWidth: 2.6, lineCap: .round))
        // Rim and foot.
        context.fill(Path(roundedRect: CGRect(x: 13, y: 6, width: 74, height: 7), cornerRadius: 3.5), with: .color(tint))
        context.fill(Path(roundedRect: CGRect(x: 13, y: 6, width: 74, height: 7), cornerRadius: 3.5), with: .color(.white.opacity(0.25)))
        if method == .hybrid {
            context.fill(Path(roundedRect: CGRect(x: 31, y: 42, width: 38, height: 11), cornerRadius: 4), with: .color(tint))
            context.fill(Path(roundedRect: CGRect(x: 64, y: 44, width: 17, height: 6), cornerRadius: 3), with: .color(.white.opacity(0.8)))
        } else {
            context.fill(Path(roundedRect: CGRect(x: 28, y: 43, width: 44, height: 6), cornerRadius: 3), with: .color(tint))
        }
        // The glass below.
        var glass = Path()
        glass.move(to: CGPoint(x: 36, y: 56))
        glass.addLine(to: CGPoint(x: 64, y: 56))
        glass.addCurve(to: CGPoint(x: 74, y: 94), control1: CGPoint(x: 80, y: 68), control2: CGPoint(x: 84, y: 94))
        glass.addLine(to: CGPoint(x: 26, y: 94))
        glass.addCurve(to: CGPoint(x: 36, y: 56), control1: CGPoint(x: 16, y: 94), control2: CGPoint(x: 20, y: 68))
        glass.closeSubpath()
        context.fill(glass, with: .color(Color.primary.opacity(0.13)))
        fill(context, in: glass, top: 60, bottom: 94)
        context.stroke(glass, with: .color(Color.primary.opacity(0.3)), style: StrokeStyle(lineWidth: 2.4, lineJoin: .round))
    }

    private func drawCup(_ context: GraphicsContext) {
        // The portafilter with its two streams.
        context.fill(Path(roundedRect: CGRect(x: 22, y: 8, width: 56, height: 13), cornerRadius: 5), with: .color(tint))
        context.fill(Path(roundedRect: CGRect(x: 40, y: 20, width: 20, height: 7), cornerRadius: 3), with: .color(tint.opacity(0.8)))
        for x in [43.0, 54.0] {
            context.fill(Path(roundedRect: CGRect(x: x, y: 27, width: 3.4, height: 28), cornerRadius: 1.7), with: .color(Self.crema))
        }
        var handle = Path()
        handle.addArc(center: CGPoint(x: 76, y: 60), radius: 10, startAngle: .degrees(-80), endAngle: .degrees(95), clockwise: false)
        context.stroke(handle, with: .color(tint), style: StrokeStyle(lineWidth: 5.5, lineCap: .round))
        var cup = Path()
        cup.move(to: CGPoint(x: 22, y: 45))
        cup.addLine(to: CGPoint(x: 78, y: 45))
        cup.addCurve(to: CGPoint(x: 60, y: 84), control1: CGPoint(x: 78, y: 70), control2: CGPoint(x: 72, y: 84))
        cup.addLine(to: CGPoint(x: 40, y: 84))
        cup.addCurve(to: CGPoint(x: 22, y: 45), control1: CGPoint(x: 28, y: 84), control2: CGPoint(x: 22, y: 70))
        cup.closeSubpath()
        context.fill(cup, with: .color(Color.primary.opacity(0.13)))
        fill(context, in: cup, top: 50, bottom: 84)
        context.stroke(cup, with: .color(tint), style: StrokeStyle(lineWidth: 3.5, lineJoin: .round))
        context.fill(Path(roundedRect: CGRect(x: 18, y: 88, width: 64, height: 6), cornerRadius: 3), with: .color(tint))
    }
}

/// One coffee bean.
struct BeanGlyph: View {
    var color = Color(red: 0.62, green: 0.38, blue: 0.21)
    var filled = true

    var body: some View {
        Canvas { context, size in
            let rect = CGRect(x: size.width * 0.16, y: size.height * 0.04, width: size.width * 0.68, height: size.height * 0.92)
            let bean = Path(ellipseIn: rect)
            guard filled else {
                context.stroke(bean, with: .color(Color.secondary.opacity(0.35)), style: StrokeStyle(lineWidth: 1.5, dash: [3, 3]))
                return
            }
            context.fill(bean, with: .color(color))
            var crease = Path()
            crease.move(to: CGPoint(x: rect.midX, y: rect.minY + 1))
            crease.addCurve(to: CGPoint(x: rect.midX, y: rect.maxY - 1),
                            control1: CGPoint(x: rect.minX + rect.width * 0.12, y: rect.minY + rect.height * 0.36),
                            control2: CGPoint(x: rect.maxX - rect.width * 0.12, y: rect.minY + rect.height * 0.64))
            context.stroke(crease, with: .color(.black.opacity(0.4)), style: StrokeStyle(lineWidth: max(size.width * 0.07, 1.2), lineCap: .round))
        }
        .rotationEffect(.degrees(24))
        .accessibilityHidden(true)
    }
}

/// A coffee bag in the color of the process with a bean in the color of the roast, for beans without a photo.
struct BeanBagArt: View {
    let roast: RoastLevel
    let process: ProcessMethod

    var body: some View {
        GeometryReader { geo in
            let side = min(geo.size.width, geo.size.height)
            ZStack {
                LinearGradient(colors: [process.tint.opacity(0.42), process.tint.opacity(0.16)],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                bag(side)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .accessibilityHidden(true)
    }

    private func bag(_ side: CGFloat) -> some View {
        ZStack(alignment: .top) {
            RoundedRectangle(cornerRadius: side * 0.07, style: .continuous)
                .fill(process.tint.gradient)
                .frame(width: side * 0.52, height: side * 0.74)
            // The folded top.
            RoundedRectangle(cornerRadius: side * 0.03, style: .continuous)
                .fill(Color.black.opacity(0.2))
                .frame(width: side * 0.52, height: side * 0.12)
            Circle()
                .fill(Color.white.opacity(0.9))
                .frame(width: side * 0.34, height: side * 0.34)
                .overlay { BeanGlyph(color: BeanPlaceholder.tint(roast)).frame(width: side * 0.22, height: side * 0.24) }
                .offset(y: side * 0.24)
        }
        .rotationEffect(.degrees(-4))
        .shadow(color: .black.opacity(0.18), radius: side * 0.04, y: side * 0.03)
    }
}
