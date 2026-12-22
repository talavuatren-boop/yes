package com.example.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountAndPlansSheet(
    sessionState: AuthSessionState,
    activeTier: SubscriptionTier,
    monthlyUsageCount: Int,
    cloudScoresCount: Int,
    hasActiveScore: Boolean,
    authBusy: Boolean,
    onSignInWithGoogle: () -> Unit,
    onContinueAsGuest: () -> Unit,
    onSignOut: () -> Unit,
    onSelectTier: (SubscriptionTier) -> Unit,
    onSyncActiveScoreToCloud: () -> Unit,
    onOpenOwnerDashboard: () -> Unit,
    onOpenGuide: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val c = StudioTheme.colors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        contentColor = c.textPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Account & Studio Plans",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Google Sync, Guest Mode & Conservatory Tiers",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenGuide,
                        modifier = Modifier.size(48.dp).testTag("account_guide_button")
                    ) {
                        Icon(Icons.Outlined.HelpOutline, contentDescription = "Hướng dẫn Tài khoản & Gói", tint = c.primary)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = c.textSecondary)
                    }
                }
            }

            // Identity Panel (Google Signed-In vs Guest)
            Surface(
                color = c.surfaceElevated,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, c.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (sessionState) {
                        is AuthSessionState.SignedIn -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        color = c.secondaryContainer,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, c.secondary),
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = sessionState.displayName.take(1).uppercase(),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = c.secondary
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sessionState.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = sessionState.email.ifBlank { "Google Account Connected" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = onSignOut,
                                    enabled = !authBusy,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, c.border),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("sign_out_button")
                                ) {
                                    Text("Sign Out", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Cloud Scores: $cloudScoresCount  ·  AI Runs: $monthlyUsageCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.secondary
                                )
                                Button(
                                    onClick = onSyncActiveScoreToCloud,
                                    enabled = hasActiveScore && !authBusy,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.secondary,
                                        contentColor = c.onSecondary
                                    ),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("cloud_sync_score_button")
                                ) {
                                    Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Backup Score", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        AuthSessionState.Guest -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.PersonOutline,
                                    contentDescription = null,
                                    tint = c.secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Guest Studio Session",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.textPrimary
                                    )
                                    Text(
                                        text = "All scores & audio work offline. Sign in with Google to sync plans & scores.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textSecondary
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onSignInWithGoogle,
                                    enabled = !authBusy,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.secondary,
                                        contentColor = c.onSecondary
                                    ),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .heightIn(min = 48.dp)
                                        .testTag("google_sign_in_button")
                                ) {
                                    if (authBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = c.onSecondary
                                        )
                                    } else {
                                        Icon(Icons.Outlined.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Sign in with Google", style = MaterialTheme.typography.labelLarge)
                                }
                                OutlinedButton(
                                    onClick = onContinueAsGuest,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, c.border),
                                    modifier = Modifier
                                        .weight(0.9f)
                                        .heightIn(min = 48.dp)
                                        .testTag("continue_as_guest_button")
                                ) {
                                    Text("Guest", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = c.border.copy(alpha = 0.6f))
                    OutlinedButton(
                        onClick = onOpenOwnerDashboard,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_owner_console_button")
                    ) {
                        Icon(
                            Icons.Outlined.AdminPanelSettings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = c.secondary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Owner & Admin Console",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.textPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Text(
                        text = "Includes Device-Local Owner Vault (PIN + Android Keystore encryption).",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            }

            // Plan Selector (Free, Basic, Pro, Ultra)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "SUBSCRIPTION TIERS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = c.secondary
                )
                if (sessionState is AuthSessionState.SignedIn) {
                    Text(
                        text = "Cloud tiers are enforced server-side. Paid upgrades require verified billing or an Owner/Admin grant.",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            }

            SubscriptionTier.entries.forEach { tier ->
                val selected = tier == activeTier
                Surface(
                    color = if (selected) c.primaryContainer else c.surfaceElevated,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 0.9.dp,
                        color = if (selected) c.secondary else c.border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectTier(tier) }
                        .minimumInteractiveComponentSize()
                        .testTag("plan_tier_${tier.code.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = tier.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary
                                )
                                Surface(
                                    color = if (selected) c.secondary else c.surfaceHighest,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = if (selected) "Active" else tier.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) c.onSecondary else c.textSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = tier.priceLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = c.secondary
                            )
                        }
                        Text(
                            text = tier.aiQuotaLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary
                        )
                        tier.highlights.forEach { line ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = if (selected) c.secondary else c.success,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
