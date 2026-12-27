package app.lipstick.tryon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.lipstick.tryon.R
import app.lipstick.tryon.model.SHADES

const val NO_SHADE = -1
const val CUSTOM_SHADE = -2

private val RAINBOW = Brush.sweepGradient((0..360 step 60).map { Color.hsv(it.toFloat(), 0.8f, 1f) })

/**
 * Shade circles, a strength slider and the photo button. [selected] is a position in [SHADES],
 * [NO_SHADE], or [CUSTOM_SHADE], which also opens the colour picker. That can be folded away to see
 * the face behind it, and the colour stays.
 */
@Composable
fun ShadePicker(
    selected: Int,
    onSelect: (Int) -> Unit,
    custom: PickedColor,
    onCustom: (PickedColor) -> Unit,
    intensity: Float,
    onIntensity: (Float) -> Unit,
    saving: Boolean,
    onPhoto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bare = stringResource(R.string.no_lipstick)
    val yours = stringResource(R.string.custom_color)
    val strength = stringResource(R.string.strength)
    var pickerOpen by rememberSaveable { mutableStateOf(true) }
    Column(
        modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).navigationBarsPadding().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selected == CUSTOM_SHADE && pickerOpen) ColorPicker(custom, onCustom, Modifier.padding(horizontal = 20.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected == CUSTOM_SHADE) {
                // Takes the width it needs, which is the same for every colour, so the slider stays put.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("#%06X".format(custom.rgb), color = Color.White, fontFamily = FontFamily.Monospace, maxLines = 1)
                    FoldButton(pickerOpen) { pickerOpen = !pickerOpen }
                }
            } else {
                Text(SHADES.getOrNull(selected)?.name ?: bare, Modifier.weight(1f), Color.White)
            }
            Slider(
                value = intensity,
                onValueChange = onIntensity,
                modifier = Modifier.weight(1.1f).semantics { contentDescription = strength },
                enabled = selected != NO_SHADE,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
            )
            PhotoButton(saving, onPhoto)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { Swatch(bare, null, selected == NO_SHADE) { onSelect(NO_SHADE) } }
            item {
                Swatch(yours, RAINBOW, selected == CUSTOM_SHADE) {
                    pickerOpen = selected != CUSTOM_SHADE || !pickerOpen
                    onSelect(CUSTOM_SHADE)
                }
            }
            itemsIndexed(SHADES) { i, shade ->
                val color = SolidColor(Color(0xFF000000 or shade.rgb.toLong()))
                Swatch(shade.name, color, selected == i) { onSelect(i) }
            }
        }
    }
}

/** An arrow that points down to fold the colour picker away, and up to bring it back. */
@Composable
private fun FoldButton(open: Boolean, onClick: () -> Unit) {
    IconButton(onClick, colors = IconButtonDefaults.iconButtonColors(Color.White.copy(alpha = 0.2f), Color.White)) {
        Icon(
            painterResource(R.drawable.ic_fold),
            stringResource(if (open) R.string.hide_picker else R.string.show_picker),
            Modifier.rotate(if (open) 0f else 180f),
        )
    }
}

@Composable
private fun PhotoButton(saving: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.take_photo)
    Box(
        Modifier.size(60.dp).clip(CircleShape)
            .clickable(enabled = !saving, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .border(3.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (saving) {
            CircularProgressIndicator(Modifier.size(32.dp), Color.White)
        } else {
            Box(Modifier.size(46.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun Swatch(name: String, fill: Brush?, selected: Boolean, onClick: () -> Unit) {
    // The touch area is larger than the circle, so shades are easy to hit.
    Box(
        Modifier.size(56.dp).clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(44.dp)
                .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color.White.copy(alpha = 0.4f), CircleShape)
                .padding(5.dp).clip(CircleShape).background(fill ?: SolidColor(Color.Transparent)),
            contentAlignment = Alignment.Center,
        ) {
            if (fill == null) Text("✕", color = Color.White)
        }
    }
}
