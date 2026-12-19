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
                            text = "MULTI-ENGINE OMR PIPELINE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = c.primary
                        )
                        Text(
                            text = "Score Reader · Audiveris · Clarity-OMR (Self-Hosted · Free)",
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
                        text = "Host omr-backend via Docker Compose (no paid APIs). Audiveris uses AGPL-3.0; Clarity-OMR uses GPL-3.0 code & CC-BY-SA-4.0 weights; oemer uses MIT.",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            }

            // Per-engine honest status & license rows
            OmrEngineId.entries.forEach { engine ->
                val status = engineStatuses.firstOrNull { it.engine == engine }
                val ready = status?.available == true || engine == OmrEngineId.SCORE_READER
                Surface(
                    color = c.surfaceElevated,
                    border = BorderStroke(0.7.dp, if (ready) c.success.copy(alpha = 0.45f) else c.border),
                    shape = RoundedCornerShape(6.dp),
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
                                    color = c.textPrimary
                                )
                                Text(
                                    text = engine.licenseLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted
                                )
                            }
                            Text(
                                text = status?.detail ?: if (engine == OmrEngineId.SCORE_READER) "On-device engine ready" else "Backend not configured",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = if (ready) c.successContainer else c.surface,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (status?.available == true && backendUrl.isNotBlank()) "Server Ready"
                                else if (engine == OmrEngineId.SCORE_READER) "On-Device"
                                else "Offline",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ready) c.success else c.textMuted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            if (lastConsensus != null) {
                HorizontalDivider(thickness = 0.7.dp, color = c.border)
                Text(
                    text = "LAST RUN: ${lastConsensus.overallConfidencePercent}% verified · Selected: ${lastConsensus.primarySelectedEngine.displayName} · ${lastConsensus.disagreements.size} disagreement(s)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (lastConsensus.disagreements.isEmpty()) c.success else c.warning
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
