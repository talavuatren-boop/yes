package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.music.omr.*
import com.example.ui.theme.StudioTheme

@Composable
fun MultiEngineOmrCard(
    backendUrl: String,
    engineStatuses: List<EngineHealthInfo>,
    lastConsensus: MultiEngineConsensusResult?,
    panelBg: Color,
    onSaveBackendUrl: (String) -> Unit,
    onRefreshStatuses: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    var urlDraft by remember(backendUrl) { mutableStateOf(backendUrl) }
    var editingUrl by remember { mutableStateOf(false) }

    Surface(
        color = panelBg,
        border = BorderStroke(0.9.dp, c.hairlineAccent.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("multi_engine_omr_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Hub, contentDescription = null, tint = c.primary)
                    Column {
                        Text(
                            text = "AUDIVERIS OMR PIPELINE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = c.primary
                        )
                        Text(
                            text = "Audiveris 5.11.0 (Primary) · homr (Optional Photos) · Free",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row {
                    IconButton(
                        onClick = onRefreshStatuses,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_omr_engines_button")
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = "Refresh OMR engine statuses",
                            tint = c.textSecondary
                        )
                    }
                    IconButton(
                        onClick = { editingUrl = !editingUrl },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_omr_backend_url_button")
                    ) {
                        Icon(
                            if (editingUrl) Icons.Outlined.Close else Icons.Outlined.Settings,
                            contentDescription = "Configure self-hosted OMR server URL",
                            tint = c.textSecondary
                        )
                    }
                }
            }

            if (editingUrl) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("Self-hosted omr-backend URL") },
                        placeholder = { Text("http://192.168.1.50:8080") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("omr_backend_url_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                urlDraft = ""
                                onSaveBackendUrl("")
                                editingUrl = false
                            },
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("On-Device Only")
                        }
                        Button(
                            onClick = {
                                onSaveBackendUrl(urlDraft)
                                editingUrl = false
                            },
                            shape = RoundedCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.primary,
                                contentColor = c.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("save_omr_backend_url_button")
                        ) {
                            Text("Save & Check")
                        }
                    }
                    Text(
                        text = "Run `docker compose up --build` inside omr-backend/. Use http://10.0.2.2:8080 for emulator or an https:// tunnel for devices. Audiveris 5.11.0 uses AGPL-3.0 (publish source link if exposed publicly).",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            }

            val audiverisStatus = engineStatuses.firstOrNull { it.engine == OmrEngineId.AUDIVERIS }
            val anyOnline = backendUrl.isNotBlank() && engineStatuses.any { it.available }
            val overallTone = when {
                anyOnline -> StudioBadgeTone.ONLINE
                backendUrl.isBlank() -> StudioBadgeTone.NOT_CONFIGURED
                else -> StudioBadgeTone.OFFLINE
            }
            val overallLabel = when {
                anyOnline -> "Online"
                backendUrl.isBlank() -> "Not configured"
                else -> "Offline"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioStatusBadge(text = overallLabel, tone = overallTone, showDot = true)
                Text(
                    text = audiverisStatus?.detail ?: if (backendUrl.isBlank()) {
                        "Set self-hosted Audiveris URL for full PDF OMR."
                    } else {
                        "Server unreachable — offline draft fallback active."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { editingUrl = !editingUrl },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (editingUrl) "Hide" else "Details", style = MaterialTheme.typography.labelSmall, color = c.secondary)
                }
            }

            if (editingUrl) {
                // Per-engine honest status & license rows
                OmrEngineId.entries.forEach { engine ->
                    val status = engineStatuses.firstOrNull { it.engine == engine }
                    val serverReady = status?.available == true && backendUrl.isNotBlank()
                    val (badgeText, badgeTone) = when {
                        serverReady -> "Online" to StudioBadgeTone.ONLINE
                        engine == OmrEngineId.CLARITY_OMR -> "Disabled" to StudioBadgeTone.DISABLED
                        engine == OmrEngineId.HOMR && backendUrl.isBlank() -> "Experimental" to StudioBadgeTone.EXPERIMENTAL
                        backendUrl.isBlank() && engine == OmrEngineId.SCORE_READER -> "Offline" to StudioBadgeTone.OFFLINE
                        backendUrl.isBlank() -> "Not configured" to StudioBadgeTone.NOT_CONFIGURED
                        else -> "Offline" to StudioBadgeTone.OFFLINE
                    }
                    Surface(
                        color = c.surfaceElevated,
                        border = BorderStroke(StudioTokens.BorderHairline, c.border),
                        shape = StudioTokens.ControlShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = engine.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = engine.licenseLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textMuted,
                                        maxLines = 1
                                    )
                                }
                                Text(
                                    text = status?.detail ?: when (engine) {
                                        OmrEngineId.SCORE_READER -> "Offline Draft CV fallback only (not a neural model)"
                                        OmrEngineId.CLARITY_OMR -> "Disabled — off default path (terms unverified)"
                                        OmrEngineId.HOMR -> "Experimental second opinion for skewed photos"
                                        else -> "Self-hosted backend not configured"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StudioStatusBadge(text = badgeText, tone = badgeTone)
                        }
                    }
                }
            }

            if (lastConsensus != null) {
                HorizontalDivider(thickness = 0.7.dp, color = c.border)
                val gateColor = when (lastConsensus.qualityGateStatus) {
                    "VERIFIED" -> c.success
                    "REVIEW_REQUIRED" -> c.warning
                    else -> c.error
                }
                val gateLabel = when (lastConsensus.qualityGateStatus) {
                    "VERIFIED" -> "VERIFIED"
                    "REVIEW_REQUIRED" -> "REVIEW REQUIRED"
                    else -> "DRAFT ONLY — DO NOT TRUST"
                }
                Text(
                    text = "LAST RUN [$gateLabel]: ${lastConsensus.overallConfidencePercent}% · ${lastConsensus.primarySelectedEngine.displayName} · ${lastConsensus.disagreements.size} disagreement(s)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = gateColor
                )
                val okEngines = lastConsensus.perEngineResults.filter { it.status == EngineRunStatus.OK }
                if (okEngines.size >= 2) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        lastConsensus.categoryComparisons.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { metric ->
                                    Text(
                                        text = "${metric.category.label}: ${metric.agreementPercent}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (metric.conflictCount > 0) c.warning else c.textSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
