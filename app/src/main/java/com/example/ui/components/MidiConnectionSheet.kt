package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.example.audio.MidiDeviceRecord
import com.example.ui.theme.StudioTheme

/**
 * Shared Global USB & Bluetooth MIDI Connection Manager sheet used across
 * Learn Piano, Waterfall Player, and Production Studio.
 * Displays ONLY real Android MidiManager hardware devices — never fakes connections.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MidiConnectionSheet(
    isMidiSupported: Boolean,
    devices: List<MidiDeviceRecord>,
    lastEventSummary: String,
    onRefresh: () -> Unit,
    onConnect: (Int) -> Unit,
    onDisconnect: (Int) -> Unit,
    onReconnectAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = StudioTheme.colors
    val connectedCount = devices.count { it.isConnected }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        contentColor = c.textPrimary,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kết nối MIDI Toàn cục",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = if (connectedCount > 0) {
                            "$connectedCount thiết bị đang kết nối · Dùng chung cho Learn, Waterfall & Studio"
                        } else {
                            "USB MIDI & Bluetooth MIDI (đã ghép đôi qua hệ thống)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("midi_refresh_button")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Quét lại thiết bị MIDI", tint = c.primary)
                }
            }

            // Live MIDI event telemetry pill
            Surface(
                color = if (connectedCount > 0) c.successContainer else c.surfaceElevated,
                border = BorderStroke(1.dp, if (connectedCount > 0) c.success.copy(alpha = 0.4f) else c.border),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (connectedCount > 0) c.success else c.textMuted)
                    )
                    Text(
                        text = lastEventSummary,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (connectedCount > 0) c.success else c.textSecondary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (devices.isNotEmpty() && connectedCount < devices.size) {
                        TextButton(
                            onClick = onReconnectAll,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Kết nối lại", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            if (!isMidiSupported) {
                Surface(
                    color = c.warningSurface,
                    border = BorderStroke(1.dp, c.warning.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = c.warning)
                        Text(
                            text = "Thiết bị Android này không báo hỗ trợ dịch vụ android.software.midi. Bạn vẫn có thể dùng bàn phím cảm ứng hoặc bàn phím máy tính.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary
                        )
                    }
                }
            } else if (devices.isEmpty()) {
                Surface(
                    color = c.surfaceElevated,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cable,
                            contentDescription = null,
                            tint = c.primary,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = "Chưa phát hiện đàn MIDI thật nào",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                        Text(
                            text = "• USB MIDI: Cắm cáp USB-OTG từ đàn piano điện vào máy.\n• Bluetooth MIDI: Ghép đôi đàn trong Cài đặt Bluetooth / ứng dụng MIDI BLE rồi bấm Quét lại.\n• Hệ thống KHÔNG tạo kết nối giả lập và luôn ưu tiên tín hiệu MIDI thật khi có kết nối.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(devices, key = { it.id }) { dev ->
                        Surface(
                            color = if (dev.isConnected) c.primaryContainer.copy(alpha = 0.5f) else c.surfaceElevated,
                            border = BorderStroke(1.dp, if (dev.isConnected) c.primary.copy(alpha = 0.45f) else c.border),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (dev.transportLabel.contains("Bluetooth")) Icons.Outlined.BluetoothConnected else Icons.Outlined.Usb,
                                    contentDescription = dev.transportLabel,
                                    tint = if (dev.isConnected) c.primary else c.textMuted,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dev.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(dev.transportLabel)
                                            if (dev.manufacturer.isNotBlank()) append(" · ${dev.manufacturer}")
                                            append(" · ${dev.outputPortCount} port")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (dev.isConnected) {
                                    OutlinedButton(
                                        onClick = { onDisconnect(dev.id) },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("midi_disconnect_${dev.id}")
                                    ) {
                                        Text("Ngắt", style = MaterialTheme.typography.labelSmall)
                                    }
                                } else {
                                    Button(
                                        onClick = { onConnect(dev.id) },
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("midi_connect_${dev.id}")
                                    ) {
                                        Text("Kết nối", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
