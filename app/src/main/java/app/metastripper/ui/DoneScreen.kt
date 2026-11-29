package app.metastripper.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.metastripper.data.CleanResult
import app.metastripper.data.ImageProcessor
import app.metastripper.data.formatBytes
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoneScreen(
    results: List<CleanResult>,
    isSaving: Boolean,
    onShare: () -> Unit,
    onSaveAll: () -> Unit,
    onStartOver: () -> Unit,
) {
    val ok = results.filter { it.ok }
    val failed = results.size - ok.size
    val allSaved = ok.isNotEmpty() && ok.all { it.savedUri != null }
    val allVerified = ok.isNotEmpty() && ok.all { it.verified }
    val removedTotal = ok.sumOf { it.removedBytes.toLong() }
    val scheme = MaterialTheme.colorScheme

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onStartOver) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "header") {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SuccessBadge(success = ok.isNotEmpty())
                    Spacer(Modifier.height(24.dp))
                    Text(
                        when {
                            ok.isEmpty() -> "Couldn't clean these photos"
                            failed == 0 -> "All clean!"
                            else -> "${ok.size} of ${results.size} cleaned"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (ok.isNotEmpty()) {
                        Text(
                            "${plural(ok.size, "photo", "photos")} · ${formatBytes(removedTotal)} of hidden data removed",
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (allVerified) {
                        Spacer(Modifier.height(16.dp))
                        Pill(
                            "Verified: nothing left behind",
                            scheme.primaryContainer,
                            scheme.onPrimaryContainer,
                            icon = Icons.Rounded.VerifiedUser,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }

            if (ok.isNotEmpty()) {
                item(key = "actions") {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onShare,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Share")
                            }
                            FilledTonalButton(
                                onClick = onSaveAll,
                                enabled = !allSaved && !isSaving,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp),
                            ) {
                                when {
                                    isSaving -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    allSaved -> Icon(Icons.Rounded.Done, contentDescription = null)
                                    else -> Icon(Icons.Rounded.Download, contentDescription = null)
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(if (allSaved) "Saved" else "Save")
                            }
                        }
                        if (allSaved) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "In Pictures/${ImageProcessor.GALLERY_FOLDER}",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }

            items(results, key = { it.item.id }) { result -> ResultRow(result) }

            item(key = "again") {
                TextButton(onClick = onStartOver, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Clean more photos")
                }
            }
        }
    }
}

@Composable
private fun SuccessBadge(success: Boolean) {
    val scale = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(128.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(CircleShape)
            .background(if (success) scheme.primaryContainer else scheme.errorContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (success) Icons.Rounded.Done else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (success) scheme.onPrimaryContainer else scheme.onErrorContainer,
            modifier = Modifier.size(64.dp),
        )
    }
}

@Composable
private fun ResultRow(result: CleanResult) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = result.file ?: result.item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceVariant),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    result.outputName.ifBlank { result.item.name },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = when {
                    result.error != null -> result.error
                    result.saveError != null -> "Cleaned, but not saved: ${result.saveError}"
                    else -> buildList {
                        add("Removed ${formatBytes(result.removedBytes.toLong())}")
                        if (result.keptOrientation) add("rotation kept")
                        if (result.reencoded) add("converted to JPEG")
                    }.joinToString(" · ")
                }
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result.error != null || result.saveError != null) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                if (result.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
                contentDescription = if (result.ok) "Cleaned" else "Failed",
                tint = if (result.ok) scheme.primary else scheme.error,
            )
        }
    }
}
