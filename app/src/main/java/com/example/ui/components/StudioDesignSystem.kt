package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioTheme

/**
 * Shared commercial workstation design tokens inspired by MuseScore Studio & Dorico.
 * Every screen imports these tokens so radii, spacing, borders, and status colors stay unified.
 */
object StudioTokens {
    val RadiusXs: Dp = 4.dp
    val RadiusSm: Dp = 6.dp
    val RadiusMd: Dp = 8.dp
    val RadiusLg: Dp = 10.dp

    val SpaceXs: Dp = 4.dp
    val SpaceSm: Dp = 8.dp
    val SpaceMd: Dp = 12.dp
    val SpaceLg: Dp = 16.dp
    val SpaceXl: Dp = 20.dp

    val BorderHairline: Dp = 0.8.dp
    val BorderStandard: Dp = 1.dp

    val CompactBreakpoint: Dp = 600.dp
    val WideBreakpoint: Dp = 720.dp
    val MaxContentWidth: Dp = 960.dp

    val CardShape get() = RoundedCornerShape(RadiusMd)
    val PanelShape get() = RoundedCornerShape(RadiusLg)
    val ControlShape get() = RoundedCornerShape(RadiusSm)
    val BadgeShape get() = RoundedCornerShape(RadiusXs)
}

enum class StudioBadgeTone {
    ONLINE,
    OFFLINE,
    DISABLED,
    NOT_CONFIGURED,
    EXPERIMENTAL,
    ACCENT,
    INFO
}

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    goldAccent: Boolean = false,
    elevated: Boolean = false,
    containerColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(StudioTokens.SpaceMd),
    content: @Composable ColumnScope.() -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerColor ?: if (elevated) c.surfaceElevated else c.surface,
        border = BorderStroke(
            width = if (goldAccent) StudioTokens.BorderStandard else StudioTokens.BorderHairline,
            color = if (goldAccent) c.hairlineAccent.copy(alpha = 0.8f) else c.border.copy(alpha = 0.78f)
        ),
        shape = StudioTokens.CardShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm),
            content = content
        )
    }
}

@Composable
fun StudioSectionHeader(
    label: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = StudioTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = c.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(StudioTokens.SpaceSm))
            trailing()
        }
    }
}

@Composable
fun StudioStatusBadge(
    text: String,
    tone: StudioBadgeTone,
    modifier: Modifier = Modifier,
    showDot: Boolean = false
) {
    val c = StudioTheme.colors
    val (bg, fg, borderCol) = when (tone) {
        StudioBadgeTone.ONLINE -> Triple(c.successContainer, c.success, c.success.copy(alpha = 0.55f))
        StudioBadgeTone.OFFLINE -> Triple(c.surfaceHighest, c.textMuted, c.border)
        StudioBadgeTone.DISABLED -> Triple(c.surfaceHighest.copy(alpha = 0.7f), c.textMuted, c.border.copy(alpha = 0.6f))
        StudioBadgeTone.NOT_CONFIGURED -> Triple(c.warningSurface, c.warning, c.warning.copy(alpha = 0.55f))
        StudioBadgeTone.EXPERIMENTAL -> Triple(c.primaryContainer, c.accentPurple, c.accentPurple.copy(alpha = 0.6f))
        StudioBadgeTone.ACCENT -> Triple(c.secondaryContainer, c.onSecondaryContainer, c.secondary.copy(alpha = 0.55f))
        StudioBadgeTone.INFO -> Triple(c.primaryContainer, c.onPrimaryContainer, c.accentPurple.copy(alpha = 0.45f))
    }
    Surface(
        modifier = modifier,
        color = bg,
        border = BorderStroke(0.7.dp, borderCol),
        shape = StudioTokens.BadgeShape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(fg)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StudioPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    gold: Boolean = true
) {
    val c = StudioTheme.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = StudioTokens.ControlShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (gold) c.secondary else c.primary,
            contentColor = if (gold) c.onSecondary else c.onPrimary
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StudioSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val c = StudioTheme.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = StudioTokens.ControlShape,
        border = BorderStroke(StudioTokens.BorderHairline, c.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = c.surfaceElevated,
            contentColor = c.textPrimary
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = c.secondary)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun <T> StudioSegmentedTabs(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector)? = null
) {
    val c = StudioTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = c.bg,
        border = BorderStroke(StudioTokens.BorderHairline, c.border),
        shape = StudioTokens.ControlShape
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                val fg = if (isSelected) c.onSecondaryContainer else c.textSecondary
                Surface(
                    color = if (isSelected) c.secondaryContainer else Color.Transparent,
                    border = BorderStroke(
                        width = if (isSelected) 0.9.dp else 0.dp,
                        color = if (isSelected) c.secondary.copy(alpha = 0.6f) else Color.Transparent
                    ),
                    shape = RoundedCornerShape(StudioTokens.RadiusXs),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(StudioTokens.RadiusXs))
                        .clickable { onSelect(item) }
                        .heightIn(min = 48.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon(item),
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = label(item),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StudioEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null
) {
    val c = StudioTheme.colors
    StudioCard(
        modifier = modifier,
        contentPadding = PaddingValues(StudioTokens.SpaceXl)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = c.primaryContainer,
                border = BorderStroke(0.8.dp, c.accentPurple.copy(alpha = 0.4f)),
                shape = StudioTokens.CardShape,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = c.secondary, modifier = Modifier.size(22.dp))
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
            if (actions != null) {
                Spacer(Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
        }
    }
}

@Composable
fun FocusModeRestorePill(
    label: String = "Show UI",
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Surface(
        color = c.surface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.7f)),
        shape = StudioTokens.ControlShape,
        modifier = modifier
            .clip(StudioTokens.ControlShape)
            .clickable(onClick = onRestore)
            .heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = c.secondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
