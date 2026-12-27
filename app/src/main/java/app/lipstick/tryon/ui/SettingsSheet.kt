package app.lipstick.tryon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.lipstick.tryon.BuildConfig
import app.lipstick.tryon.R
import app.lipstick.tryon.model.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Slides up from the bottom. Every switch works at once, so there is nothing to confirm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(options: Options, onChange: (Options) -> Unit, onClose: () -> Unit) {
    var showLicences by rememberSaveable { mutableStateOf(false) }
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
            Column(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { showLicences = true }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text(stringResource(R.string.licences), style = MaterialTheme.typography.bodyLarge)
                About(stringResource(R.string.licences_about, BuildConfig.VERSION_NAME))
            }
        }
    }
    if (showLicences) Licences { showLicences = false }
}

@Composable
private fun About(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** Every licence in the app. The text is long, so it is read in the background and drawn line by line. */
@Composable
private fun Licences(onClose: () -> Unit) {
    val context = LocalContext.current
    val lines by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { context.assets.open("licences.txt").bufferedReader().use { it.readLines() } }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                IconButton(onClose, Modifier.padding(horizontal = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_licences))
                }
                LazyColumn(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)) {
                    items(lines) { line ->
                        if (line.startsWith("# ")) {
                            Text(line.drop(2), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                        } else {
                            Text(line, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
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
            About(stringResource(about))
        }
        Switch(on, onCheckedChange = null)
    }
}
