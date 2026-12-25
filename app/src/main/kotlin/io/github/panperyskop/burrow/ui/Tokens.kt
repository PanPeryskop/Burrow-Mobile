package io.github.panperyskop.burrow.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.ui.theme.FunnelDisplay
import io.github.panperyskop.burrow.ui.theme.LocalDark
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class Mood { Idle, Live, Trouble }

private val Family: List<RoundedPolygon> by lazy {
    listOf(
        MaterialShapes.Cookie7Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Pentagon,
        MaterialShapes.Arch,
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Gem,
        MaterialShapes.Slanted,
        MaterialShapes.Ghostish,
        MaterialShapes.Sunny,
        MaterialShapes.Bun,
        MaterialShapes.Cookie9Sided,
        MaterialShapes.PuffyDiamond,
        MaterialShapes.Fan,
        MaterialShapes.Clover8Leaf,
    )
}

fun shapeOf(id: String): RoundedPolygon = Family[Math.floorMod(id.fold(7) { sum, c -> sum * 31 + c.code }, Family.size)]

class Tint(val fill: Color, val on: Color, val soft: Color, val onSoft: Color)

private fun oklch(light: Float, chroma: Float, hue: Float): Color =
    Color(light, chroma * cos(hue), chroma * sin(hue), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)

fun tintOf(color: UInt, dark: Boolean): Tint {
    val lab = Color(color.toInt() or 0xFF000000.toInt()).convert(ColorSpaces.Oklab)
    val hue = atan2(lab.blue, lab.green)
    val chroma = hypot(lab.green, lab.blue).coerceAtMost(0.17f)
    return if (dark) {
        Tint(oklch(0.80f, chroma * 0.85f, hue), oklch(0.24f, chroma * 0.6f, hue), oklch(0.33f, chroma * 0.5f, hue), oklch(0.93f, chroma * 0.35f, hue))
    } else {
        Tint(oklch(0.55f, chroma, hue), Color.White, oklch(0.90f, chroma * 0.42f, hue), oklch(0.28f, chroma * 0.6f, hue))
    }
}

@Composable
fun hostTint(host: HostItem): Tint {
    val dark = LocalDark.current
    return remember(host.color, dark) { tintOf(host.color, dark) }
}

@Composable
fun Token(host: HostItem, size: Dp, modifier: Modifier = Modifier, mood: Mood = Mood.Idle) {
    val tint = hostTint(host)
    val scheme = MaterialTheme.colorScheme
    Badge(
        shape = shapeOf(host.id),
        size = size,
        mood = mood,
        fill = if (mood == Mood.Trouble) scheme.error else tint.fill,
        on = if (mood == Mood.Trouble) scheme.onError else tint.on,
        text = host.initials,
        modifier = modifier,
    )
}

@Composable
fun Badge(
    shape: RoundedPolygon,
    size: Dp,
    fill: Color,
    on: Color,
    modifier: Modifier = Modifier,
    mood: Mood = Mood.Idle,
    text: String = "",
    content: (@Composable () -> Unit)? = null,
) {
    val away = if (mood == Mood.Trouble) MaterialShapes.Burst else MaterialShapes.SoftBurst
    val morph = remember(shape, away) { Morph(shape.normalized(), away.normalized()) }
    val turn by animateFloatAsState(
        targetValue = when (mood) {
            Mood.Idle -> 0f
            Mood.Live -> 0.32f
            Mood.Trouble -> 1f
        },
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "mood",
    )
    val spin = if (mood == Mood.Live) {
        val endless = rememberInfiniteTransition(label = "live")
        val angle by endless.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "spin")
        angle
    } else {
        0f
    }
    val path = remember { Path() }
    val matrix = remember { Matrix() }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            path.rewind()
            morph.toPath(turn.coerceIn(0f, 1f), path)
            matrix.reset()
            matrix.scale(this.size.width, this.size.height)
            path.transform(matrix)
            rotate(spin) { drawPath(path, fill) }
        }
        if (content != null) {
            content()
        } else if (text.isNotEmpty()) {
            val px = with(LocalDensity.current) { (size * 0.33f).toSp() }
            Text(
                text,
                Modifier.clearAndSetSemantics { },
                color = on,
                style = TextStyle(fontFamily = FunnelDisplay, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = px, letterSpacing = 0.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 9.dp) {
    Canvas(modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape)) { drawRect(color) }
}

fun Color.hex(): UInt = toArgb().toUInt()
