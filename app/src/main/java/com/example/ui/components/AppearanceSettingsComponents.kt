package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.hands.HandSkinPreset
import com.example.ui.theme.AppGuiMode
import com.example.ui.theme.FallingNotePalette
import com.example.ui.theme.LuxuryNoirPalette
import com.example.ui.theme.StudioTheme
import com.example.ui.theme.ThemeAdaptationMode
import kotlin.math.roundToInt

@Composable
fun GuiAndHandAppearanceSection(
    guiMode: AppGuiMode,
    onGuiModeChange: (AppGuiMode) -> Unit,
    handSkinPreset: HandSkinPreset? = null,
    onHandSkinChange: ((HandSkinPreset) -> Unit)? = null,
    stageSettings: StageAppearanceSettings? = null,
    onStageSettingsChange: ((StageAppearanceSettings) -> Unit)? = null,
    onPickCustomBackground: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // GUI Mode Selector (GUI 1 Studio Noir vs GUI 2 Falling Note)
        Surface(
            color = c.surfaceElevated,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(0.9.dp, c.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Palette,
                        contentDescription = null,
                        tint = c.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "WORKSPACE GUI MODE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = c.secondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppGuiMode.entries.forEach { mode ->
                        val selected = guiMode == mode
                        val p = if (mode == AppGuiMode.LUXURY_NOIR) LuxuryNoirPalette else FallingNotePalette
                        Surface(
                            color = if (selected) c.primaryContainer else c.surface,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 0.9.dp,
                                color = if (selected) c.secondary else c.border
                            ),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onGuiModeChange(mode) }
                                .minimumInteractiveComponentSize()
                                .testTag("gui_mode_${mode.name.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(p.bg)
                                                .border(1.dp, c.border, CircleShape)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(p.accentPurple)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(p.secondary)
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = c.secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = mode.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Hand Style Selector (3D Studio Default, Noel Festive, Noir Silk, Crystal 3D)
        if (handSkinPreset != null && onHandSkinChange != null) {
            Surface(
                color = c.surfaceElevated,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.9.dp, c.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PanTool,
                            contentDescription = null,
                            tint = c.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "3D VIRTUAL HAND MODEL",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = c.secondary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HandSkinPreset.entries.forEach { preset ->
                            val selected = handSkinPreset == preset
                            Surface(
                                color = if (selected) c.secondaryContainer else c.surface,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 0.9.dp,
                                    color = if (selected) c.secondary else c.border
                                ),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .widthIn(min = 128.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onHandSkinChange(preset) }
                                    .minimumInteractiveComponentSize()
                                    .testTag("hands_skin_${preset.name.lowercase()}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(11.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (preset.santaCuff) Color(0xFFD92B3D) else preset.midColor
                                                )
                                                .border(1.dp, c.border, CircleShape)
                                        )
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                            color = if (selected) c.onSecondaryContainer else c.textPrimary
                                        )
                                    }
                                    Text(
                                        text = preset.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Stage Appearance, Theme Adaptation, Waterfall Landscape & Custom Background Controls
        if (stageSettings != null && onStageSettingsChange != null) {
            Surface(
                color = c.surfaceElevated,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.9.dp, c.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = c.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "STAGE APPEARANCE & DISPLAY",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = c.secondary
                        )
                    }

                    // Light / Dark / Auto Theme Adaptation
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Theme Adaptation",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ThemeAdaptationMode.entries.forEach { mode ->
                                val selected = stageSettings.themeAdaptationMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onStageSettingsChange(stageSettings.copy(themeAdaptationMode = mode))
                                    },
                                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("theme_adapt_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }

                    // Waterfall Landscape Requirement Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Waterfall Landscape Lock",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary
                            )
                            Text(
                                text = "Auto-rotate Piano Player into full-keybed widescreen",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                        Switch(
                            checked = stageSettings.waterfallRequireLandscape,
                            onCheckedChange = { checked ->
                                onStageSettingsChange(stageSettings.copy(waterfallRequireLandscape = checked))
                            },
                            modifier = Modifier.testTag("waterfall_landscape_switch")
                        )
                    }

                    // Stage Backdrop Presets + Custom Photo Picker
                    Text(
                        text = "Stage Backdrop",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textPrimary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StageBackgroundPreset.entries.forEach { preset ->
                            val selected = stageSettings.backgroundPreset == preset
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (preset == StageBackgroundPreset.CUSTOM_PHOTO && onPickCustomBackground != null) {
                                        onPickCustomBackground()
                                    } else {
                                        onStageSettingsChange(stageSettings.copy(backgroundPreset = preset))
                                    }
                                },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("bg_preset_${preset.name.lowercase()}")
                            )
                        }
                    }

                    if (onPickCustomBackground != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPickCustomBackground,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("pick_custom_background_button")
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (stageSettings.customBackgroundUri != null) "Change Photo" else "Pick Photo",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            if (stageSettings.customBackgroundUri != null) {
                                OutlinedButton(
                                    onClick = {
                                        onStageSettingsChange(
                                            stageSettings.copy(
                                                backgroundPreset = StageBackgroundPreset.NONE,
                                                customBackgroundUri = null
                                            )
                                        )
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, c.border),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Clear", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    // Blur & Clarity sliders
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Blur ${stageSettings.backgroundBlurDp.roundToInt()}dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary,
                            modifier = Modifier.width(64.dp)
                        )
                        Slider(
                            value = stageSettings.backgroundBlurDp,
                            onValueChange = { v ->
                                onStageSettingsChange(stageSettings.copy(backgroundBlurDp = v))
                            },
                            valueRange = 0f..24f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Clarity ${(stageSettings.backgroundClarity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary,
                            modifier = Modifier.width(64.dp)
                        )
                        Slider(
                            value = stageSettings.backgroundClarity,
                            onValueChange = { v ->
                                onStageSettingsChange(stageSettings.copy(backgroundClarity = v))
                            },
                            valueRange = 0.2f..1.0f,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Ambient Particles toggle + style
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Stage Particles",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary
                        )
                        Switch(
                            checked = stageSettings.particlesEnabled,
                            onCheckedChange = { enabled ->
                                onStageSettingsChange(stageSettings.copy(particlesEnabled = enabled))
                            },
                            modifier = Modifier.testTag("stage_particles_switch")
                        )
                    }
                    if (stageSettings.particlesEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ParticleStyle.entries.forEach { pStyle ->
                                FilterChip(
                                    selected = stageSettings.particleStyle == pStyle,
                                    onClick = {
                                        onStageSettingsChange(stageSettings.copy(particleStyle = pStyle))
                                    },
                                    label = { Text(pStyle.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
