package app.lipstick.tryon.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.lipstick.tryon.R
import app.lipstick.tryon.model.Options

/** Slides up from the bottom. Every switch works at once, so there is nothing to confirm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(options: Options, onChange: (Options) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.settings),
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            Toggle(R.string.every_face, R.string.every_face_about, options.everyFace) { onChange(options.copy(everyFace = it)) }
            Toggle(R.string.spare_hands, R.string.spare_hands_about, options.spareHands) { onChange(options.copy(spareHands = it)) }
            Toggle(R.string.mirror_selfies, R.string.mirror_selfies_about, options.mirrorSelfies) {
                onChange(options.copy(mirrorSelfies = it))
            }
            Toggle(R.string.brighter, R.string.brighter_about, options.brighterInDim) { onChange(options.copy(brighterInDim = it)) }
            Toggle(R.string.keep_screen_on, R.string.keep_screen_on_about, options.keepScreenOn) {
                onChange(options.copy(keepScreenOn = it))
            }
        }
    }
}

@Composable
private fun Toggle(title: Int, about: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        // The whole row is the button, so it is easy to hit and read out as one thing.
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(about),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Switch(on, onCheckedChange = null)
    }
}
