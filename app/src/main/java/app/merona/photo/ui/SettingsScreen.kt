package app.merona.photo.ui

import androidx.compose.foundation.background
import app.merona.photo.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.merona.photo.ai.AiPackRepository
import app.merona.photo.ai.ModelRepository

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onManageModels: () -> Unit = {},
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val importedCount = remember { PresetStore.all(context).size }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.9.7"
    }
    LaunchedEffect(Unit) {
        ModelRepository.init(context)
        AiPackRepository.init(context)
    }
    val modelState by ModelRepository.state.collectAsStateWithLifecycle()
    val packState by AiPackRepository.state.collectAsStateWithLifecycle()
    val defaultModel = ModelRepository.defaultModel()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenHeader(
            title = "Settings",
            subtitle = "Appearance, models, and engine",
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_merona_horizontal),
                contentDescription = "Merona",
                modifier = Modifier.height(38.dp),
            )
            Column(horizontalAlignment = Alignment.End) {
                Text("Camera and photo editor", color = palette.muted, style = MeronaType.labelSmall)
                Text("v$versionName", color = palette.subtle, style = MeronaType.numericSmall)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsGroup(title = "Appearance") {
                Column(Modifier.padding(16.dp)) {
                    Text("Theme", color = palette.text, style = MeronaType.body)
                    Text(
                        text = "Camera and editor canvas remain neutral dark for accurate color.",
                        color = palette.muted,
                        style = MeronaType.bodySmall,
                        modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(palette.surfaceRaised)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val active = mode == themeMode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(CircleShape)
                                    .background(if (active) palette.surface else palette.surfaceRaised)
                                    .then(
                                        if (active) Modifier.border(1.dp, palette.hairline, CircleShape)
                                        else Modifier
                                    )
                                    .clickable { onTheme(mode) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (active) palette.accent else palette.muted,
                                    style = MeronaType.label,
                                )
                            }
                        }
                    }
                }
            }

            SettingsGroup(title = "Tools & Models") {
                val installedCount = modelState.installed.size
                val packsReady = packState.installed.size
                val subtitle = when {
                    defaultModel != null ->
                        "Removal: ${defaultModel.name} · $packsReady AI packs ready"
                    installedCount > 0 || packsReady > 0 ->
                        "$installedCount removal models · $packsReady AI packs"
                    else -> "Download models and AI feature packs on demand"
                }
                SettingRow(
                    title = "AI models",
                    subtitle = subtitle,
                    trailing = {
                        Text(
                            text = "Manage",
                            color = palette.accent,
                            style = MeronaType.label,
                        )
                    },
                    onClick = onManageModels,
                )
            }

            SettingsGroup(title = "Engine") {
                SettingRow(
                    title = "Render pipeline",
                    subtitle = "merona-core · Linear f32 · wgpu",
                    trailing = {
                        Text(versionName, color = palette.muted, style = MeronaType.numeric)
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 1.dp,
                    color = palette.hairline,
                )
                SettingRow(
                    title = "Imported presets",
                    subtitle = "Stored locally on device",
                    trailing = {
                        Text(
                            text = importedCount.toString(),
                            color = palette.muted,
                            style = MeronaType.numeric,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    val palette = MeronaColors
    Column {
        Text(
            text = title,
            color = palette.muted,
            style = MeronaType.label,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.surface)
                .border(1.dp, palette.hairline, RoundedCornerShape(18.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
) {
    val palette = MeronaColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = palette.text, style = MeronaType.body)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = palette.muted, style = MeronaType.bodySmall)
        }
        trailing()
    }
}
