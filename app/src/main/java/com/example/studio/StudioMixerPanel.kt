package com.example.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.StudioEmptyState
import com.example.ui.components.StudioSectionHeader
import com.example.ui.components.StudioTokens
import com.example.ui.theme.StudioTheme

/**
 * Multi-channel Studio Mixer with live peak metering, Volume/Pan/Mute/Solo per channel,
 * Reverb/Delay/3-band EQ/Compressor effect inserts, and Master bus strip.
 */
@Composable
fun StudioMixerPanel(
    project: StudioProject,
    trackPeaks: Map<String, Float>,
    masterPeak: Float,
    onUpdateTrack: (String, (StudioTrack) -> StudioTrack) -> Unit,
    onUpdateMasterVolume: (Float) -> Unit,
    onUpdateMasterFx: (StudioFxState) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(StudioTokens.SpaceMd),
        verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceMd)
    ) {
        StudioSectionHeader(
            label = "Multi-Channel Mixer",
            subtitle = "Real-time gain, stereo pan, mute/solo & peak metering"
        )

        if (project.tracks.isEmpty()) {
            StudioEmptyState(
                icon = Icons.Outlined.Tune,
                title = "Chưa có track nào trong Mixer",
                description = "Hãy thêm nhạc cụ ở tab Arrange hoặc Instruments để trộn âm lượng, pan và Mute/Solo tại đây."
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            project.tracks.forEach { track ->
                val col = Color(track.colorArgb)
                val peak = (trackPeaks[track.id] ?: 0f).coerceIn(0f, 1f)
                Surface(
                    color = c.surface,
                    border = BorderStroke(StudioTokens.BorderHairline, col.copy(alpha = 0.55f)),
                    shape = StudioTokens.CardShape,
                    modifier = Modifier.width(126.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(col)
                        )
                        Text(
                            text = track.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.instrument.shortName,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted,
                            maxLines = 1
                        )

                        // Live stereo level meter bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(c.bg)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(peak)
                                    .background(if (peak > 0.85f) c.error else if (peak > 0.6f) c.warning else c.success)
                            )
                        }

                        // Volume Slider
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Vol ${(track.volume * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary
                            )
                            Slider(
                                value = track.volume,
                                onValueChange = { v -> onUpdateTrack(track.id) { it.copy(volume = v) } },
                                valueRange = 0f..1.2f,
                                colors = SliderDefaults.colors(thumbColor = col, activeTrackColor = col)
                            )
                        }

                        // Pan Slider
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val panTxt = when {
                                track.pan < -0.08f -> "L ${(-track.pan * 100).toInt()}"
                                track.pan > 0.08f -> "R ${(track.pan * 100).toInt()}"
                                else -> "Center"
                            }
                            Text("Pan $panTxt", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                            Slider(
                                value = track.pan,
                                onValueChange = { p -> onUpdateTrack(track.id) { it.copy(pan = p) } },
                                valueRange = -1f..1f
                            )
                        }

                        // Mute / Solo buttons
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                color = if (track.muted) c.errorSurface else c.surfaceElevated,
                                border = BorderStroke(0.8.dp, if (track.muted) c.error else c.border),
                                shape = StudioTokens.ControlShape,
                                onClick = { onUpdateTrack(track.id) { it.copy(muted = !it.muted) } },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "M",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (track.muted) c.error else c.textSecondary
                                    )
                                }
                            }
                            Surface(
                                color = if (track.solo) c.secondaryContainer else c.surfaceElevated,
                                border = BorderStroke(0.8.dp, if (track.solo) c.secondary else c.border),
                                shape = StudioTokens.ControlShape,
                                onClick = { onUpdateTrack(track.id) { it.copy(solo = !it.solo) } },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "S",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (track.solo) c.secondary else c.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        // Master Bus & Real DSP Effect Inserts
        StudioSectionHeader(
            label = "Master Bus & Effects",
            subtitle = "Applied in real time across synthesized tracks and offline WAV export"
        )
        Surface(
            color = c.surface,
            border = BorderStroke(StudioTokens.BorderStandard, c.hairlineAccent.copy(alpha = 0.7f)),
            shape = StudioTokens.CardShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Master Gain", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    Text("${(project.masterVolume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = c.secondary)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.bg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(masterPeak.coerceIn(0f, 1f))
                            .background(if (masterPeak > 0.9f) c.error else c.secondary)
                    )
                }
                Slider(
                    value = project.masterVolume,
                    onValueChange = onUpdateMasterVolume,
                    valueRange = 0f..1.3f,
                    colors = SliderDefaults.colors(thumbColor = c.secondary, activeTrackColor = c.secondary)
                )

                val fx = project.masterFx
                FxRow("Reverb", fx.reverbMix, 0f..0.75f) { onUpdateMasterFx(fx.copy(reverbMix = it)) }
                FxRow("Delay", fx.delayMix, 0f..0.65f) { onUpdateMasterFx(fx.copy(delayMix = it)) }
                FxRow("Compressor", fx.compressorAmount, 0f..1f) { onUpdateMasterFx(fx.copy(compressorAmount = it)) }
                FxRow("EQ Low", fx.eqLowGain, -1f..1f) { onUpdateMasterFx(fx.copy(eqLowGain = it)) }
                FxRow("EQ Mid", fx.eqMidGain, -1f..1f) { onUpdateMasterFx(fx.copy(eqMidGain = it)) }
                FxRow("EQ High", fx.eqHighGain, -1f..1f) { onUpdateMasterFx(fx.copy(eqHighGain = it)) }
            }
        }
    }
}

@Composable
private fun FxRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val c = StudioTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            Text(
                if (range.start < 0f) "${if (value >= 0) "+" else ""}${(value * 100).toInt()}%" else "${(value * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = c.textPrimary
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
