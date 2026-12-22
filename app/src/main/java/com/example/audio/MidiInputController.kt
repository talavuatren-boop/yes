package com.example.audio

import android.content.Context
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Snapshot of a real hardware/BLE MIDI device reported by Android's [MidiManager].
 */
data class MidiDeviceRecord(
    val id: Int,
    val name: String,
    val manufacturer: String,
    val transportLabel: String,
    val outputPortCount: Int,
    val isConnected: Boolean
)

/**
 * Live hardware MIDI event listener shared across Learn Piano, Waterfall, and Production Studio.
 */
interface GlobalMidiEventListener {
    fun onMidiNoteOn(midi: Int, velocity: Int, channel: Int) {}
    fun onMidiNoteOff(midi: Int, channel: Int) {}
    fun onSustainPedal(isDown: Boolean) {}
}

/**
 * Global Hardware USB & Bluetooth MIDI manager using Android's MidiManager (API 24+).
 * Decodes multi-event MIDI packets & running status in real time:
 * - 0x90 / 0x80 Note-On & Note-Off with full 1..127 velocity
 * - 0xB0 CC64 Sustain Pedal (Damper), CC66 Sostenuto, CC67 Soft
 * - 0xE0 14-bit Pitch Bend (+/- 2 semitones)
 * Never fabricates devices or falls back to microphone estimation.
 */
class MidiInputController(
    private val context: Context,
    private val playbackEngine: PlaybackEngine
) {
    companion object {
        private const val TAG = "MidiInputController"
    }

    private val _connectedDevices = MutableStateFlow<List<String>>(emptyList())
    val connectedDevices: StateFlow<List<String>> = _connectedDevices.asStateFlow()

    private val _availableDevices = MutableStateFlow<List<MidiDeviceRecord>>(emptyList())
    val availableDevices: StateFlow<List<MidiDeviceRecord>> = _availableDevices.asStateFlow()

    private val _lastEventSummary = MutableStateFlow<String>("Chưa có tín hiệu MIDI")
    val lastEventSummary: StateFlow<String> = _lastEventSummary.asStateFlow()

    val isMidiSupported: Boolean by lazy {
        runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_MIDI)
        }.getOrDefault(false)
    }

    private val midiManager: MidiManager? by lazy {
        if (!isMidiSupported) null else context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    }

    private val discoveredInfos = ConcurrentHashMap<Int, MidiDeviceInfo>()
    private val openDevices = ConcurrentHashMap<Int, MidiDevice>()
    private val openPorts = ConcurrentHashMap<Int, MutableList<MidiOutputPort>>()
    private val deviceNames = ConcurrentHashMap<Int, String>()
    private val manuallyDisconnectedIds = ConcurrentHashMap.newKeySet<Int>()
    private val listeners = CopyOnWriteArraySet<GlobalMidiEventListener>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var started = false

    fun addEventListener(listener: GlobalMidiEventListener) {
        listeners.add(listener)
    }

    fun removeEventListener(listener: GlobalMidiEventListener) {
        listeners.remove(listener)
    }

    private val receiver = object : MidiReceiver() {
        private var runningStatus = 0

        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            if (offset < 0 || count <= 0 || offset >= msg.size) return
            var i = offset
            val end = (offset + count).coerceAtMost(msg.size)
            while (i < end) {
                val b = msg[i].toInt() and 0xFF
                if (b >= 0xF8) {
                    i++
                    continue
                }
                if (b >= 0x80) {
                    if (b < 0xF0) {
                        runningStatus = b
                        i++
                    } else {
                        runningStatus = 0
                        if (b == 0xF0) {
                            while (i < end && (msg[i].toInt() and 0xFF) != 0xF7) i++
                            if (i < end) i++
                        } else if (b == 0xF1 || b == 0xF3) {
                            i += 2
                        } else if (b == 0xF2) {
                            i += 3
                        } else {
                            i++
                        }
                        continue
                    }
                } else if (runningStatus == 0) {
                    i++
                    continue
                }

                val status = runningStatus
                val eventType = status and 0xF0
                val channel = status and 0x0F
                when (eventType) {
                    0x80, 0x90, 0xA0, 0xB0, 0xE0 -> {
                        if (i + 1 >= end) break
                        val d1 = msg[i].toInt() and 0x7F
                        val d2 = msg[i + 1].toInt() and 0x7F
                        i += 2
                        handleThreeByteMidiEvent(eventType, channel, d1, d2)
                    }
                    0xC0, 0xD0 -> {
                        if (i >= end) break
                        i += 1
                    }
                    else -> i++
                }
            }
        }
    }

    private fun handleThreeByteMidiEvent(eventType: Int, channel: Int, d1: Int, d2: Int) {
        when (eventType) {
            0x90 -> {
                if (d2 > 0) {
                    playbackEngine.triggerMidiNoteOn(d1, d2)
                    _lastEventSummary.value = "Note On #$d1 · Vel $d2"
                    listeners.forEach { it.onMidiNoteOn(d1, d2, channel) }
                } else {
                    playbackEngine.triggerMidiNoteOff(d1)
                    _lastEventSummary.value = "Note Off #$d1"
                    listeners.forEach { it.onMidiNoteOff(d1, channel) }
                }
            }
            0x80 -> {
                playbackEngine.triggerMidiNoteOff(d1)
                _lastEventSummary.value = "Note Off #$d1"
                listeners.forEach { it.onMidiNoteOff(d1, channel) }
            }
            0xB0 -> {
                when (d1) {
                    64 -> {
                        val down = d2 >= 64
                        playbackEngine.setSustainPedal(down)
                        _lastEventSummary.value = if (down) "Sustain ON ($d2)" else "Sustain OFF"
                        listeners.forEach { it.onSustainPedal(down) }
                    }
                    66 -> playbackEngine.setSostenutoPedal(d2 >= 64)
                    67 -> playbackEngine.setSoftPedal(d2 >= 64)
                    123, 120 -> playbackEngine.releaseAllExternalMidiNotes()
                }
            }
            0xE0 -> {
                val bend14 = ((d2 shl 7) or d1) - 8192
                val semitones = (bend14 / 8192.0f) * 2.0f
                playbackEngine.setPitchBend(semitones)
            }
        }
    }

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            discoveredInfos[device.id] = device
            if (!manuallyDisconnectedIds.contains(device.id)) {
                openDeviceIfOutput(device)
            } else {
                refreshDeviceList()
            }
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            discoveredInfos.remove(device.id)
            manuallyDisconnectedIds.remove(device.id)
            closeDevice(device.id)
        }
    }

    fun start() {
        if (started) {
            refreshDevices()
            return
        }
        val mgr = midiManager ?: return
        started = true
        runCatching {
            @Suppress("DEPRECATION")
            mgr.registerDeviceCallback(deviceCallback, mainHandler)
            refreshDevices()
        }.onFailure {
            Log.w(TAG, "MIDI manager initialization skipped: ${it.message}")
        }
    }

    fun refreshDevices() {
        val mgr = midiManager ?: return
        runCatching {
            val existing = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mgr.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM)
            } else {
                @Suppress("DEPRECATION")
                mgr.devices.toList()
            }
            val currentIds = existing.map { it.id }.toSet()
            discoveredInfos.keys.filter { it !in currentIds }.forEach {
                discoveredInfos.remove(it)
                closeDevice(it)
            }
            existing.forEach { info ->
                discoveredInfos[info.id] = info
                if (!manuallyDisconnectedIds.contains(info.id) && info.outputPortCount > 0) {
                    openDeviceIfOutput(info)
                }
            }
            refreshDeviceList()
        }.onFailure {
            Log.w(TAG, "MIDI refresh error: ${it.message}")
        }
    }

    fun connectDevice(deviceId: Int) {
        manuallyDisconnectedIds.remove(deviceId)
        val info = discoveredInfos[deviceId] ?: return
        openDeviceIfOutput(info)
    }

    fun disconnectDevice(deviceId: Int) {
        manuallyDisconnectedIds.add(deviceId)
        closeDevice(deviceId)
    }

    fun reconnectAll() {
        manuallyDisconnectedIds.clear()
        refreshDevices()
    }

    private fun openDeviceIfOutput(info: MidiDeviceInfo) {
        if (info.outputPortCount <= 0) return
        if (openDevices.containsKey(info.id)) return
        val mgr = midiManager ?: return
        val label = resolveDeviceLabel(info)

        runCatching {
            mgr.openDevice(info, { device ->
                if (device == null) return@openDevice
                openDevices[info.id] = device
                deviceNames[info.id] = label
                val ports = mutableListOf<MidiOutputPort>()
                for (portInfo in info.ports) {
                    if (portInfo.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT) {
                        val outPort = device.openOutputPort(portInfo.portNumber)
                        if (outPort != null) {
                            outPort.connect(receiver)
                            ports.add(outPort)
                        }
                    }
                }
                openPorts[info.id] = ports
                refreshDeviceList()
            }, mainHandler)
        }
    }

    private fun resolveDeviceLabel(info: MidiDeviceInfo): String =
        info.properties.getString(MidiDeviceInfo.PROPERTY_NAME)
            ?: info.properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
            ?: "MIDI Keyboard #${info.id}"

    private fun resolveTransportLabel(info: MidiDeviceInfo): String = when (info.type) {
        MidiDeviceInfo.TYPE_USB -> "USB MIDI"
        MidiDeviceInfo.TYPE_BLUETOOTH -> "Bluetooth MIDI"
        MidiDeviceInfo.TYPE_VIRTUAL -> "Virtual MIDI"
        else -> "MIDI Device"
    }

    private fun closeDevice(deviceId: Int) {
        openPorts.remove(deviceId)?.forEach { port ->
            runCatching { port.disconnect(receiver) }
            runCatching { port.close() }
        }
        openDevices.remove(deviceId)?.let { dev ->
            runCatching { dev.close() }
        }
        deviceNames.remove(deviceId)
        refreshDeviceList()
    }

    private fun refreshDeviceList() {
        _connectedDevices.value = deviceNames.values.toList()
        _availableDevices.value = discoveredInfos.values
            .filter { it.outputPortCount > 0 }
            .sortedBy { it.id }
            .map { info ->
                MidiDeviceRecord(
                    id = info.id,
                    name = resolveDeviceLabel(info),
                    manufacturer = info.properties.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER).orEmpty(),
                    transportLabel = resolveTransportLabel(info),
                    outputPortCount = info.outputPortCount,
                    isConnected = openDevices.containsKey(info.id)
                )
            }
    }

    fun stop() {
        val mgr = midiManager
        if (started && mgr != null) {
            runCatching {
                @Suppress("DEPRECATION")
                mgr.unregisterDeviceCallback(deviceCallback)
            }
        }
        started = false
        val ids = openDevices.keys.toList()
        ids.forEach { closeDevice(it) }
    }
}
