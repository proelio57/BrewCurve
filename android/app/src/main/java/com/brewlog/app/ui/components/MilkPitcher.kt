package com.brewlog.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.brewlog.app.ui.theme.GoodGreen
import com.brewlog.app.ui.theme.RoundedFont
import kotlin.math.min
import kotlin.math.sin

// Same drawing as MilkPitcherView.swift, on a grid of 230 × 200.

private const val WIDTH = 230f
private const val HEIGHT = 200f
internal const val PITCHER_RATIO = WIDTH / HEIGHT

private val Milk = Color(0xFFFAF5EB)
private val Outline = Color(0xFF8E8E93)

/** The body with the spout on the right. The rim rises a little towards the spout. */
private val Body = Path().apply {
    moveTo(73f, 18f)
    lineTo(187f, 13f)
    // The rounded lip of the spout.
    cubicTo(193f, 12.5f, 198f, 10f, 202f, 7f)
    cubicTo(207f, 5f, 209f, 9f, 207f, 14f)
    cubicTo(202f, 28f, 196f, 46f, 195f, 68f)
    lineTo(198f, 176f)
    cubicTo(198f, 185f, 193f, 190f, 184f, 190f)
    lineTo(78f, 190f)
    cubicTo(69f, 190f, 64f, 185f, 65f, 176f)
    close()
}

private val Handle = Path().apply {
    moveTo(71f, 32f)
    lineTo(30f, 32f)
    cubicTo(20f, 32f, 14f, 38f, 15f, 48f)
    lineTo(20f, 108f)
    cubicTo(21f, 116f, 24f, 121f, 30f, 126f)
    lineTo(65f, 160f)
}

/** The milk from the bottom up to just below the rim. The surface ripples as it rises and rests with the weight. */
private fun milkPath(level: Float) = Path().apply {
    if (level <= 0.005f) return@apply
    val surface = 190 - 158 * min(level, 1f)
    moveTo(0f, HEIGHT)
    for (x in 0..232 step 4) lineTo(x.toFloat(), surface + sin(x / 16f + level * 40) * 1.5f)
    lineTo(232f, HEIGHT)
    close()
}

/**
 * A steel milk pitcher, cut open: it fills with the milk on the scale and is full at the target ([level] 1). The weight
 * stands inside. The outline turns green when the target is [reached].
 */
@Composable
fun MilkPitcher(level: Float, weight: String, reached: Boolean, label: String, modifier: Modifier = Modifier) {
    // Only the milk moves smoothly: the number changes at once.
    val filled by animateFloatAsState(level, if (ValueAnimator.areAnimatorsEnabled()) tween(300) else snap(), label = "milk")
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val steel = if (dark) listOf(Color(0xFF48484A), Color(0xFF3A3A3C), Color(0xFF48484A))
        else listOf(Color(0xFFC7C7CC), Color(0xFFD1D1D6), Color(0xFFC7C7CC))
    val number = MaterialTheme.colorScheme.onSurface
    val outline = if (reached) GoodGreen else Outline
    val measurer = rememberTextMeasurer()
    Canvas(modifier.clearAndSetSemantics { contentDescription = label; stateDescription = weight }) {
        val unit = size.width / WIDTH
        // The drawing's units, whatever the font size of the phone: it has to fit into the pitcher.
        fun text(size: Float) = measurer.measure(weight, TextStyle(fontFamily = RoundedFont, fontFeatureSettings = "tnum",
            fontWeight = FontWeight.Bold, fontSize = (size * unit).toSp()), maxLines = 1, softWrap = false)
        val wide = text(42f)
        val layout = if (wide.size.width > 122 * unit) text(42f * 122 * unit / wide.size.width) else wide
        // The middle of the body, without spout and handle.
        val at = Offset(131 * unit - layout.size.width / 2f, 114 * unit - layout.size.height / 2f)

        fun drawing(block: DrawScope.() -> Unit) = scale(unit, unit, Offset.Zero, block)
        val milk = milkPath(filled)
        drawing {
            drawPath(Handle, outline, style = Stroke(9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(Body, Brush.horizontalGradient(steel, 64f, 208f))
        }
        drawText(layout, number, at)
        // The milk covers the lower part of the number, the same number in black stands on top of it.
        drawing { clipPath(Body) { drawPath(milk, Milk) } }
        val scaled = Path().apply { addPath(milk); transform(androidx.compose.ui.graphics.Matrix().apply { scale(unit, unit) }) }
        clipPath(scaled) { drawText(layout, Color.Black, at) }
        drawing { drawPath(Body, outline, style = Stroke(4f, join = StrokeJoin.Round)) }
    }
}
