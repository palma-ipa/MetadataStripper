package app.metastripper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.metastripper.data.CleanMode
import app.metastripper.data.MetaCategory
import app.metastripper.data.PhotoItem
import app.metastripper.data.formatBytes
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    items: List<PhotoItem>,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
    onAddMore: () -> Unit,
    onClean: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(plural(items.size, "photo", "photos")) },
                navigationIcon = {
                    IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, contentDescription = "Clear all") }
                },
                actions = {
                    IconButton(onClick = onAddMore) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Add more photos")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onClean,
                icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                text = { Text("Strip metadata") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 104.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") { SummaryCard(items) }
            items(items, key = { it.id }) { item ->
                PhotoCard(item = item, onRemove = { onRemove(item.id) }, modifier = Modifier.animateItem())
            }
        }
    }
}

private class Look(
    val container: Color,
    val content: Color,
    val icon: ImageVector?,
    val title: String,
    val body: String,
)

@Composable
private fun SummaryCard(items: List<PhotoItem>) {
    val scanned = items.count { it.analysis != null }
    val withLocation = items.count { it.analysis?.hasLocation == true }
    val withMeta = items.count { it.analysis?.hasMetadata == true }
    val scheme = MaterialTheme.colorScheme

    val look = when {
        scanned < items.size -> Look(
            scheme.surfaceContainerHigh, scheme.onSurface, null,
            "Scanning photos… $scanned of ${items.size}", "Looking for hidden data",
        )
        withLocation > 0 -> Look(
            scheme.errorContainer, scheme.onErrorContainer, Icons.Rounded.TravelExplore,
            if (withLocation == 1) "1 photo reveals where it was taken"
            else "$withLocation photos reveal where they were taken",
            "Stripping removes GPS and all other hidden data. Tap a photo to see details.",
        )
        withMeta > 0 -> Look(
            scheme.tertiaryContainer, scheme.onTertiaryContainer, Icons.Rounded.Layers,
            "Hidden data found in ${plural(withMeta, "photo", "photos")}",
            "Tap a photo to see what's inside.",
        )
        else -> Look(
            scheme.primaryContainer, scheme.onPrimaryContainer, Icons.Rounded.VerifiedUser,
            "No metadata found",
            "You can still clean them to be sure.",
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = look.container, contentColor = look.content),
    ) {
        Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = look.icon
            if (icon == null) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                    color = look.content,
                )
            } else {
                Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(look.title, style = MaterialTheme.typography.titleMedium)
                Text(look.body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PhotoCard(item: PhotoItem, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val analysis = item.analysis
    val scheme = MaterialTheme.colorScheme

    Card(
        onClick = { if (analysis != null) expanded = !expanded },
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceVariant),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name.ifBlank { "Loading…" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = listOfNotNull(
                    analysis?.takeIf { it.error == null }?.format?.label,
                    item.sizeBytes.takeIf { it > 0 }?.let { formatBytes(it) },
                ).joinToString(" · ")
                if (details.isNotEmpty()) {
                    Text(details, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        analysis == null -> Pill("Scanning…", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
                        analysis.error != null -> Pill(
                            "Can't read", scheme.errorContainer, scheme.onErrorContainer, icon = Icons.Rounded.ErrorOutline,
                        )
                        !analysis.hasMetadata -> Pill(
                            "Clean", scheme.primaryContainer, scheme.onPrimaryContainer, icon = Icons.Rounded.Check,
                        )
                        else -> {
                            if (analysis.has(MetaCategory.LOCATION)) {
                                Pill("Location", scheme.error, scheme.onError, icon = Icons.Rounded.LocationOn)
                            }
                            if (analysis.has(MetaCategory.DEVICE)) {
                                Pill("Device", scheme.secondaryContainer, scheme.onSecondaryContainer, icon = Icons.Rounded.PhotoCamera)
                            }
                            if (analysis.has(MetaCategory.TIME)) {
                                Pill("Date", scheme.secondaryContainer, scheme.onSecondaryContainer, icon = Icons.Rounded.AccessTime)
                            }
                            if (analysis.has(MetaCategory.AUTHOR)) {
                                Pill("Author", scheme.secondaryContainer, scheme.onSecondaryContainer, icon = Icons.Rounded.Person)
                            }
                            if (analysis.removedBytes > 0) {
                                Pill(formatBytes(analysis.removedBytes.toLong()), scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (analysis != null && analysis.mode == CleanMode.REENCODE && analysis.error == null) {
                        Pill("Converts to JPEG", scheme.tertiaryContainer, scheme.onTertiaryContainer, icon = Icons.Rounded.AutoFixHigh)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove from list", tint = scheme.onSurfaceVariant)
                }
                if (analysis?.hasMetadata == true || analysis?.mode == CleanMode.REENCODE) {
                    Icon(
                        Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Hide details" else "Show details",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.rotate(chevron),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded && analysis != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            if (analysis != null) MetadataDetails(analysis)
        }
    }
}

@Composable
private fun MetadataDetails(analysis: app.metastripper.data.Analysis) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        HorizontalDivider(color = scheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        if (analysis.mode == CleanMode.REENCODE) {
            Text(
                "This format can't be edited losslessly, so the cleaned copy is saved as a high-quality JPEG.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
        }
        if (analysis.groups.isEmpty()) {
            Text("No readable metadata found.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        analysis.groups.forEachIndexed { index, group ->
            if (index > 0) Spacer(Modifier.height(14.dp))
            val isLocation = group.category == MetaCategory.LOCATION
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    categoryIcon(group.category),
                    contentDescription = null,
                    tint = if (isLocation) scheme.error else scheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    group.category.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isLocation) scheme.error else scheme.primary,
                )
            }
            Spacer(Modifier.height(6.dp))
            group.entries.forEach { (key, value) ->
                Row(modifier = Modifier.padding(vertical = 3.dp)) {
                    Text(
                        key,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(0.38f),
                    )
                    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.62f))
                }
            }
        }
    }
}

private fun categoryIcon(category: MetaCategory): ImageVector = when (category) {
    MetaCategory.LOCATION -> Icons.Rounded.LocationOn
    MetaCategory.DEVICE -> Icons.Rounded.PhotoCamera
    MetaCategory.TIME -> Icons.Rounded.AccessTime
    MetaCategory.AUTHOR -> Icons.Rounded.Person
    MetaCategory.HIDDEN -> Icons.Rounded.Layers
}
