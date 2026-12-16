package app.merona.photo.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.merona.photo.ai.AiModelPack
import app.merona.photo.ai.AiPackCatalog
import app.merona.photo.ai.AiPackRepository
import app.merona.photo.ai.AiPackUiState
import app.merona.photo.ai.DeviceMemory
import app.merona.photo.ai.DeviceMemoryReader
import app.merona.photo.ai.DownloadState
import app.merona.photo.ai.DownloadStatus
import app.merona.photo.ai.InpaintModel
import app.merona.photo.ai.ModelCatalog
import app.merona.photo.ai.ModelRepository
import app.merona.photo.ai.ModelUiState
import app.merona.photo.ai.formatBytes

@Composable
fun ModelSettingsScreen(onBack: () -> Unit) {
    val palette = MeronaColors
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        ModelRepository.init(context)
        AiPackRepository.init(context)
    }
    val state by ModelRepository.state.collectAsStateWithLifecycle()
    val packState by AiPackRepository.state.collectAsStateWithLifecycle()
    val memory = remember { DeviceMemoryReader.read(context) }
    var wifiOnly by remember { mutableStateOf(ModelRepository.wifiOnly()) }
    var deleteTarget by remember { mutableStateOf<InpaintModel?>(null) }
    var packDeleteTarget by remember { mutableStateOf<AiModelPack?>(null) }
    var defaultPrompt by remember { mutableStateOf<InpaintModel?>(null) }
    var previousInstalled by remember { mutableStateOf<Set<String>?>(null) }

    LaunchedEffect(state.installed, state.loading) {
        if (state.loading) return@LaunchedEffect
        val previous = previousInstalled
        previousInstalled = state.installed
        if (previous == null) return@LaunchedEffect
        val added = state.installed - previous
        if (added.size == 1 && state.defaultId == null) {
            defaultPrompt = ModelRepository.model(added.first())
        }
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenHeader(
            title = "AI models",
            subtitle = "Downloaded on demand. They run offline.",
            leading = {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            DeviceCard(
                memory = memory,
                storage = state.storageBytes + packState.storageBytes,
                wifiOnly = wifiOnly,
                onWifiOnly = {
                    wifiOnly = it
                    ModelRepository.setWifiOnly(it)
                },
            )

            Text(
                "Object removal models",
                color = palette.muted,
                style = MeronaType.label,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )

            if (state.installed.isNotEmpty() && state.defaultId == null) {
                InfoCard(
                    title = "Choose a default",
                    body = "Tap Use on one model. You can switch the default at any time.",
                )
            }

            state.installed
                .mapNotNull { ModelRepository.model(it) }
                .sortedBy { it.name }
                .forEach { model ->
                    ModelCard(
                        model = model,
                        state = state,
                        memory = memory,
                        onDownload = { ModelRepository.download(model.id) },
                        onRetry = { ModelRepository.retry(model.id) },
                        onCancel = { ModelRepository.cancel(model.id) },
                        onUse = { ModelRepository.setDefault(model.id) },
                        onDelete = { deleteTarget = model },
                    )
                }

            ModelRepository.models()
                .filter { it.id !in state.installed }
                .forEach { model ->
                    ModelCard(
                        model = model,
                        state = state,
                        memory = memory,
                        onDownload = { ModelRepository.download(model.id) },
                        onRetry = { ModelRepository.retry(model.id) },
                        onCancel = { ModelRepository.cancel(model.id) },
                        onUse = { ModelRepository.setDefault(model.id) },
                        onDelete = { deleteTarget = model },
                    )
                }

            Text(
                "AI feature packs",
                color = palette.muted,
                style = MeronaType.label,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
            )

            AiPackCatalog.packs.forEach { pack ->
                PackCard(
                    pack = pack,
                    state = packState,
                    memory = memory,
                    onDownload = { AiPackRepository.download(pack.id) },
                    onRetry = { AiPackRepository.retry(pack.id) },
                    onCancel = { AiPackRepository.cancel(pack.id) },
                    onDelete = { packDeleteTarget = pack },
                )
            }

            InfoCard(
                title = "How downloads work",
                body = "Each pack is fetched from its pinned source over DownloadManager, " +
                    "checked against SHA-256, then run offline. Nothing is bundled in the APK. " +
                    "You can delete any pack at any time.",
            )
        }
    }

    deleteTarget?.let { model ->
        LiquidGlassDialog(
            title = "Delete ${model.name}?",
            onDismiss = { deleteTarget = null },
            actions = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = palette.muted, style = MeronaType.label)
                }
                TextButton(onClick = {
                    ModelRepository.delete(model.id)
                    deleteTarget = null
                }) {
                    Text("Delete", color = palette.danger, style = MeronaType.label)
                }
            },
        ) {
            Text(
                "The weights are removed from this phone. You can download them again later.",
                color = palette.muted,
                style = MeronaType.body,
            )
        }
    }

    packDeleteTarget?.let { pack ->
        LiquidGlassDialog(
            title = "Delete ${pack.name}?",
            onDismiss = { packDeleteTarget = null },
            actions = {
                TextButton(onClick = { packDeleteTarget = null }) {
                    Text("Cancel", color = palette.muted, style = MeronaType.label)
                }
                TextButton(onClick = {
                    AiPackRepository.delete(pack.id)
                    packDeleteTarget = null
                }) {
                    Text("Delete", color = palette.danger, style = MeronaType.label)
                }
            },
        ) {
            Text(
                "The ${pack.sizeLabel} pack is removed from this phone. Your edits and photos stay intact.",
                color = palette.muted,
                style = MeronaType.body,
            )
        }
    }

    defaultPrompt?.let { model ->
        LiquidGlassDialog(
            title = "Use ${model.name} as default?",
            onDismiss = { defaultPrompt = null },
            actions = {
                TextButton(onClick = { defaultPrompt = null }) {
                    Text("Later", color = palette.muted, style = MeronaType.label)
                }
                TextButton(onClick = {
                    ModelRepository.setDefault(model.id)
                    defaultPrompt = null
                }) {
                    Text("Use", color = palette.accent, style = MeronaType.label)
                }
            },
        ) {
            Text(
                "${model.name} is ready. The object remover will use it unless you pick " +
                    "another installed model.",
                color = palette.muted,
                style = MeronaType.body,
            )
        }
    }
}

@Composable
private fun DeviceCard(
    memory: DeviceMemory,
    storage: Long,
    wifiOnly: Boolean,
    onWifiOnly: (Boolean) -> Unit,
) {
    val palette = MeronaColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surface)
            .border(1.dp, palette.hairline, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Text("This phone", color = palette.text, style = MeronaType.sectionTitle)
        Text(
            memory.label(),
            color = palette.muted,
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 3.dp),
        )
        Text(
            "Models stored: ${formatBytes(storage)}",
            color = palette.muted,
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 2.dp),
        )
        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(vertical = 12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Download over Wi-Fi only", color = palette.text, style = MeronaType.body)
                Text(
                    "Largest download is ${formatBytes(maxOf(
                        ModelCatalog.models.maxOf { it.downloadBytes },
                        AiPackCatalog.packs.maxOf { it.downloadBytes },
                    ))}. Mobile data is opt-in.",
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                )
            }
            Switch(
                checked = wifiOnly,
                onCheckedChange = onWifiOnly,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.onAccent,
                    checkedTrackColor = palette.accent,
                ),
            )
        }
    }
}

@Composable
private fun ModelCard(
    model: InpaintModel,
    state: ModelUiState,
    memory: DeviceMemory,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val installed = model.id in state.installed
    val download = state.downloads[model.id]
    val isDefault = state.defaultId == model.id
    val warning = memory.warningFor(model)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surface)
            .border(
                1.dp,
                if (isDefault) palette.accent.copy(alpha = 0.45f) else palette.hairline,
                RoundedCornerShape(18.dp),
            )
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(model.name, color = palette.text, style = MeronaType.sectionTitle)
                    Spacer(Modifier.size(8.dp))
                    if (isDefault) {
                        StatusPill("Default", accent = true)
                    } else if (installed) {
                        StatusPill("Installed")
                    }
                }
                Text(
                    model.summary,
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                model.sizeLabel,
                color = palette.muted,
                style = MeronaType.numericSmall,
            )
        }

        Text(
            model.description,
            color = palette.text.copy(alpha = 0.82f),
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 10.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spec("RAM", "${model.minRamGb} GB+")
            Spec("Speed", model.speed, Modifier.weight(1f))
        }
        LicenseInfo(model.license)

        Text(
            "Best for: ${model.bestFor}",
            color = palette.muted,
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )

        if (warning != null) {
            Text(
                warning,
                color = palette.danger,
                style = MeronaType.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clickable {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(model.sourceUrl)))
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = palette.subtle,
                modifier = Modifier.size(13.dp),
            )
            Text(
                model.sourceLabel,
                color = palette.subtle,
                style = MeronaType.labelSmall,
            )
        }

        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(vertical = 12.dp))

        when {
            download?.status == DownloadStatus.VERIFYING -> {
                Text("Checking the download", color = palette.muted, style = MeronaType.bodySmall)
                Spacer(Modifier.height(8.dp))
                ProgressBar(1f)
            }

            download != null && download.status != DownloadStatus.FAILED -> {
                val label = when (download.status) {
                    DownloadStatus.PAUSED -> download.message
                    else -> "Downloading ${(download.fraction * 100).toInt()}%"
                }
                Text(label, color = palette.muted, style = MeronaType.bodySmall)
                Spacer(Modifier.height(8.dp))
                ProgressBar(download.fraction)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = palette.muted, style = MeronaType.label)
                    }
                }
            }

            download?.status == DownloadStatus.FAILED -> {
                Text(
                    download.message.ifBlank { "The download failed" },
                    color = palette.danger,
                    style = MeronaType.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onRetry) {
                        Text("Try again", color = palette.accent, style = MeronaType.label)
                    }
                }
            }

            installed -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isDefault) {
                            ActionPill("Use", primary = false, onClick = onUse)
                        } else {
                            Text("Used by the object remover", color = palette.muted, style = MeronaType.bodySmall)
                        }
                    }
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${model.name}",
                            tint = palette.danger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ActionPill("Download", primary = true, onClick = onDownload, icon = true)
                }
            }
        }
    }
}

@Composable
private fun PackCard(
    pack: AiModelPack,
    state: AiPackUiState,
    memory: DeviceMemory,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val installed = pack.id in state.installed
    val download = state.downloads[pack.id]
    val warning = if (memory.totalGb + 0.15f < pack.minRamGb) {
        "This phone may run out of memory with ${pack.name}. It asks for about ${pack.minRamGb} GB of RAM."
    } else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surface)
            .border(
                1.dp,
                if (installed) palette.accent.copy(alpha = 0.35f) else palette.hairline,
                RoundedCornerShape(18.dp),
            )
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pack.name, color = palette.text, style = MeronaType.sectionTitle)
                    Spacer(Modifier.size(8.dp))
                    if (installed) StatusPill("Installed")
                }
                Text(
                    pack.summary,
                    color = palette.muted,
                    style = MeronaType.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(pack.sizeLabel, color = palette.muted, style = MeronaType.numericSmall)
        }
        Text(
            pack.description,
            color = palette.text.copy(alpha = 0.82f),
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 10.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spec("RAM", "${pack.minRamGb} GB+")
            Spec("Speed", pack.speed, Modifier.weight(1f))
        }
        LicenseInfo(pack.license)
        Text(
            "Best for: ${pack.bestFor}",
            color = palette.muted,
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "${pack.files.size} file${if (pack.files.size == 1) "" else "s"}: " +
                pack.files.joinToString(", ") { it.fileName },
            color = palette.subtle,
            style = MeronaType.labelSmall,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (warning != null) {
            Text(
                warning,
                color = palette.danger,
                style = MeronaType.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clickable {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pack.sourceUrl)))
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = palette.subtle,
                modifier = Modifier.size(13.dp),
            )
            Text(pack.sourceLabel, color = palette.subtle, style = MeronaType.labelSmall)
        }
        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(vertical = 12.dp))
        when {
            download?.status == DownloadStatus.VERIFYING -> {
                Text("Checking downloads", color = palette.muted, style = MeronaType.bodySmall)
                Spacer(Modifier.height(8.dp))
                ProgressBar(if (download.totalBytes > 0) download.downloadedBytes.toFloat() / download.totalBytes else 1f)
            }
            download != null && download.status != DownloadStatus.FAILED -> {
                val label = when (download.status) {
                    DownloadStatus.PAUSED -> download.message
                    else -> "Downloading ${(download.fraction * 100).toInt()}%"
                }
                Text(label, color = palette.muted, style = MeronaType.bodySmall)
                Spacer(Modifier.height(8.dp))
                ProgressBar(download.fraction)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = palette.muted, style = MeronaType.label)
                    }
                }
            }
            download?.status == DownloadStatus.FAILED -> {
                Text(
                    download.message.ifBlank { "The download failed" },
                    color = palette.danger,
                    style = MeronaType.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onRetry) {
                        Text("Try again", color = palette.accent, style = MeronaType.label)
                    }
                }
            }
            installed -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Ready for editing", color = palette.muted, style = MeronaType.bodySmall)
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${pack.name}",
                            tint = palette.danger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            else -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ActionPill("Download", primary = true, onClick = onDownload, icon = true)
                }
            }
        }
    }
}

@Composable
private fun Spec(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = MeronaColors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceRaised)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(label, color = palette.subtle, style = MeronaType.labelSmall)
        Text(value, color = palette.text, style = MeronaType.numericSmall, maxLines = 2)
    }
}

@Composable
private fun LicenseInfo(value: String) {
    val palette = MeronaColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceRaised)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text("License", color = palette.subtle, style = MeronaType.labelSmall)
        Text(value, color = palette.text, style = MeronaType.bodySmall)
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    val palette = MeronaColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(palette.surfaceRaised),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .background(palette.accent),
        )
    }
}

@Composable
private fun ActionPill(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    icon: Boolean = false,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (primary) palette.accent else palette.surfaceRaised)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon) {
            Icon(
                Icons.Rounded.Download,
                contentDescription = null,
                tint = if (primary) palette.onAccent else palette.text,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text,
            color = if (primary) palette.onAccent else palette.text,
            style = MeronaType.label,
        )
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    val palette = MeronaColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surface)
            .border(1.dp, palette.hairline, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Text(title, color = palette.text, style = MeronaType.sectionTitle)
        Text(
            body,
            color = palette.muted,
            style = MeronaType.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
