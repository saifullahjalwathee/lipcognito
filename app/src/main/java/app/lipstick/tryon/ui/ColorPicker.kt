package app.lipstick.tryon.ui

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.lipstick.tryon.R

/**
 * A colour as hue (0 to 360), saturation and brightness (0 to 1). Kept in this form, and not as red,
 * green and blue, so the hue is not forgotten while passing through grey or black.
 */
data class PickedColor(val hue: Float, val saturation: Float, val brightness: Float) {
    val rgb get() = Color.hsv(hue, saturation, brightness).toArgb() and 0xFFFFFF

    fun save(settings: SharedPreferences) = settings.edit {
        putFloat("hue", hue)
        putFloat("saturation", saturation)
        putFloat("brightness", brightness)
    }

    companion object {
        fun load(settings: SharedPreferences) = PickedColor(
            settings.getFloat("hue", 340f).coerceIn(0f, 360f),
            settings.getFloat("saturation", 0.75f).coerceIn(0f, 1f),
            settings.getFloat("brightness", 0.7f).coerceIn(0f, 1f),
        )
    }
}

private val HUES = (0..360 step 60).map { Color.hsv(it.toFloat(), 1f, 1f) }

/** A square for tone and a bar for hue. [onPick] is called all the while a finger moves. */
@Composable
fun ColorPicker(color: PickedColor, onPick: (PickedColor) -> Unit, modifier: Modifier = Modifier) {
    val tone = stringResource(R.string.tone)
    val hue = stringResource(R.string.hue)
    // The touch handlers outlive a recomposition, so they must look up the newest colour themselves.
    val current by rememberUpdatedState(color)
    val pick by rememberUpdatedState(onPick)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp))
                .semantics { contentDescription = tone }
                .onTouch { x, y -> pick(current.copy(saturation = x, brightness = 1 - y)) },
        ) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(color.hue, 1f, 1f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            marker(Offset(color.saturation * size.width, (1 - color.brightness) * size.height))
        }
        Canvas(
            Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(16.dp))
                .semantics { contentDescription = hue }
                .onTouch { x, _ -> pick(current.copy(hue = 360 * x)) },
        ) {
            drawRect(Brush.horizontalGradient(HUES))
            marker(Offset(color.hue / 360 * size.width, size.height / 2))
        }
    }
}

private fun DrawScope.marker(at: Offset) {
    val radius = 10.dp.toPx()
    // Kept fully inside, so it stays visible at the edges.
    val center = Offset(
        at.x.coerceIn(radius, size.width - radius),
        at.y.coerceIn(radius, size.height - radius),
    )
    drawCircle(Color.Black.copy(alpha = 0.5f), radius, center, style = Stroke(5.dp.toPx()))
    drawCircle(Color.White, radius, center, style = Stroke(3.dp.toPx()))
}

/** Reports where a finger is, from 0 to 1 across and down, from first touch until it lifts. */
private fun Modifier.onTouch(report: (Float, Float) -> Unit) =
    systemGestureExclusion().pointerInput(Unit) {
        fun report(at: Offset) =
            report((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            report(down.position)
            drag(down.id) {
                it.consume()
                report(it.position)
            }
        }
    }
