package app.metastripper.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.metastripper.MainViewModel
import app.metastripper.Stage

private enum class Screen { HOME, REVIEW, PROCESSING, DONE, SETTINGS }

@Composable
fun MetadataStripperApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSettings by rememberSaveable { mutableStateOf(false) }

    val pickPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50),
    ) { uris -> viewModel.addUris(uris) }
    val pickFiles = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> viewModel.addUris(uris) }

    // Ask once for ACCESS_MEDIA_LOCATION so the review can show real GPS data.
    // Whatever the answer, the picker opens right after.
    var pendingPick by remember { mutableStateOf<(() -> Unit)?>(null) }
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        pendingPick?.invoke()
        pendingPick = null
    }
    val withMediaLocation: (() -> Unit) -> Unit = { action ->
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (granted || viewModel.mediaLocationAsked) {
            action()
        } else {
            viewModel.mediaLocationAsked = true
            pendingPick = action
            locationPermission.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
    }
    val onPickPhotos = {
        withMediaLocation {
            pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    val onBrowseFiles = { withMediaLocation { pickFiles.launch(arrayOf("image/*")) } }

    val screen = when {
        showSettings -> Screen.SETTINGS
        else -> when (state.stage) {
            Stage.HOME -> Screen.HOME
            Stage.REVIEW -> Screen.REVIEW
            Stage.PROCESSING -> Screen.PROCESSING
            Stage.DONE -> Screen.DONE
        }
    }

    BackHandler(enabled = screen == Screen.SETTINGS) { showSettings = false }
    BackHandler(enabled = screen == Screen.REVIEW || screen == Screen.DONE) { viewModel.startOver() }
    BackHandler(enabled = screen == Screen.PROCESSING) { /* wait for processing to finish */ }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 90)) + scaleIn(tween(220, delayMillis = 90), initialScale = 0.96f))
                    .togetherWith(fadeOut(tween(90)))
            },
            label = "screen",
        ) { target ->
            when (target) {
                Screen.HOME -> HomeScreen(
                    onPickPhotos = onPickPhotos,
                    onBrowseFiles = onBrowseFiles,
                    onOpenSettings = { showSettings = true },
                )
                Screen.REVIEW -> ReviewScreen(
                    items = state.items,
                    onRemove = viewModel::removeItem,
                    onClear = viewModel::startOver,
                    onAddMore = onPickPhotos,
                    onClean = viewModel::cleanAll,
                    onOpenSettings = { showSettings = true },
                )
                Screen.PROCESSING -> ProcessingScreen(done = state.progressDone, total = state.progressTotal)
                Screen.DONE -> DoneScreen(
                    results = state.results,
                    isSaving = state.isSaving,
                    onShare = {
                        val intent = viewModel.shareIntent()
                        if (intent != null) {
                            try {
                                context.startActivity(intent)
                            } catch (e: ActivityNotFoundException) {
                                Toast.makeText(context, "No app available to share with", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onSaveAll = viewModel::saveAll,
                    onStartOver = viewModel::startOver,
                )
                Screen.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onUpdate = viewModel::updateSettings,
                    onBack = { showSettings = false },
                )
            }
        }
    }
}
