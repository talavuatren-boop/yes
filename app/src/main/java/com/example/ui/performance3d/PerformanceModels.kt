package com.example.ui.performance3d

/**
 * Selectable acoustic piano models in the 3D Performance Studio.
 */
enum class PianoInstrumentType(val displayName: String, val shortLabel: String) {
    GRAND_PIANO("Concert Grand Piano", "Grand"),
    UPRIGHT_PIANO("Studio Upright Piano", "Upright")
}

/**
 * Cabinet lacquer and wood finish presets.
 */
enum class PianoFinish(
    val displayName: String,
    val baseR: Float,
    val baseG: Float,
    val baseB: Float,
    val specularStrength: Float,
    val shininess: Float
) {
    GLOSSY_EBONY("Glossy Ebony", 0.045f, 0.045f, 0.055f, 0.92f, 96f),
    MAHOGANY_GLOSS("Mahogany Gloss", 0.24f, 0.08f, 0.05f, 0.80f, 72f),
    WALNUT_SATIN("Warm Walnut", 0.31f, 0.20f, 0.12f, 0.42f, 28f),
    IVORY_PEARL("Ivory Pearl", 0.86f, 0.83f, 0.78f, 0.86f, 84f)
}

/**
 * Lid angle presets for the Concert Grand Piano.
 */
enum class GrandLidPosition(val displayName: String, val angleDeg: Float) {
    CLOSED("Closed", 0f),
    HALF_OPEN("Half Open", 20f),
    FULLY_OPEN("Fully Open", 36f)
}

/**
 * Environment stage presets matching Piano Studio's luxury musical identity.
 */
enum class PerformanceEnvironmentPreset(
    val displayName: String,
    val skyTop: FloatArray,
    val skyBottom: FloatArray,
    val floorColor: FloatArray,
    val wallColor: FloatArray,
    val accentColor: FloatArray,
    val keyLightColor: FloatArray,
    val fillLightColor: FloatArray,
    val rimLightColor: FloatArray
) {
    DARK_STUDIO(
        displayName = "Luxury Studio",
        skyTop = floatArrayOf(0.05f, 0.04f, 0.08f),
        skyBottom = floatArrayOf(0.09f, 0.07f, 0.13f),
        floorColor = floatArrayOf(0.08f, 0.07f, 0.10f),
        wallColor = floatArrayOf(0.10f, 0.09f, 0.14f),
        accentColor = floatArrayOf(0.55f, 0.42f, 0.82f),
        keyLightColor = floatArrayOf(1.00f, 0.93f, 0.82f),
        fillLightColor = floatArrayOf(0.45f, 0.42f, 0.68f),
        rimLightColor = floatArrayOf(0.86f, 0.72f, 0.46f)
    ),
    LUXURY_ROOM(
        displayName = "Private Room",
        skyTop = floatArrayOf(0.11f, 0.08f, 0.10f),
        skyBottom = floatArrayOf(0.18f, 0.13f, 0.14f),
        floorColor = floatArrayOf(0.16f, 0.11f, 0.08f),
        wallColor = floatArrayOf(0.20f, 0.16f, 0.14f),
        accentColor = floatArrayOf(0.85f, 0.70f, 0.42f),
        keyLightColor = floatArrayOf(1.00f, 0.90f, 0.74f),
        fillLightColor = floatArrayOf(0.52f, 0.44f, 0.40f),
        rimLightColor = floatArrayOf(0.95f, 0.80f, 0.50f)
    ),
    CONCERT_HALL(
        displayName = "Concert Hall",
        skyTop = floatArrayOf(0.04f, 0.03f, 0.06f),
        skyBottom = floatArrayOf(0.14f, 0.09f, 0.07f),
        floorColor = floatArrayOf(0.22f, 0.14f, 0.09f),
        wallColor = floatArrayOf(0.16f, 0.10f, 0.08f),
        accentColor = floatArrayOf(0.90f, 0.74f, 0.44f),
        keyLightColor = floatArrayOf(1.00f, 0.94f, 0.80f),
        fillLightColor = floatArrayOf(0.40f, 0.34f, 0.48f),
        rimLightColor = floatArrayOf(0.98f, 0.86f, 0.62f)
    ),
    MINIMAL_MODERN(
        displayName = "Minimal Modern",
        skyTop = floatArrayOf(0.14f, 0.15f, 0.18f),
        skyBottom = floatArrayOf(0.22f, 0.23f, 0.27f),
        floorColor = floatArrayOf(0.20f, 0.21f, 0.23f),
        wallColor = floatArrayOf(0.24f, 0.25f, 0.28f),
        accentColor = floatArrayOf(0.68f, 0.64f, 0.88f),
        keyLightColor = floatArrayOf(0.96f, 0.97f, 1.00f),
        fillLightColor = floatArrayOf(0.58f, 0.62f, 0.72f),
        rimLightColor = floatArrayOf(0.84f, 0.78f, 0.66f)
    ),
    WARM_CLASSICAL(
        displayName = "Warm Classical",
        skyTop = floatArrayOf(0.14f, 0.10f, 0.07f),
        skyBottom = floatArrayOf(0.24f, 0.17f, 0.11f),
        floorColor = floatArrayOf(0.24f, 0.16f, 0.10f),
        wallColor = floatArrayOf(0.28f, 0.21f, 0.15f),
        accentColor = floatArrayOf(0.88f, 0.72f, 0.46f),
        keyLightColor = floatArrayOf(1.00f, 0.88f, 0.70f),
        fillLightColor = floatArrayOf(0.62f, 0.48f, 0.36f),
        rimLightColor = floatArrayOf(0.96f, 0.82f, 0.56f)
    ),
    THEATRE_STAGE(
        displayName = "Theatre Stage",
        skyTop = floatArrayOf(0.05f, 0.04f, 0.07f),
        skyBottom = floatArrayOf(0.16f, 0.12f, 0.10f),
        floorColor = floatArrayOf(0.20f, 0.14f, 0.10f),
        wallColor = floatArrayOf(0.18f, 0.13f, 0.11f),
        accentColor = floatArrayOf(0.92f, 0.72f, 0.42f),
        keyLightColor = floatArrayOf(1.00f, 0.93f, 0.78f),
        fillLightColor = floatArrayOf(0.46f, 0.40f, 0.52f),
        rimLightColor = floatArrayOf(0.98f, 0.84f, 0.58f)
    )
}

/**
 * 8 Cinematic camera presets for the 3D Performance Studio.
 */
enum class PerformanceCameraPreset(
    val displayName: String,
    val yawDeg: Float,
    val pitchDeg: Float,
    val distance: Float,
    val targetX: Float,
    val targetY: Float,
    val targetZ: Float
) {
    FULL_PIANO("Full Piano", 54f, 19f, 9.8f, 0f, 0.24f, -0.15f),
    THREE_QUARTER("3/4 View", 46f, 20f, 8.2f, 0f, 0.36f, -0.10f),
    FRONT("Front", 0f, 16f, 8.6f, 0f, 0.48f, -0.20f),
    SIDE("Side", 90f, 15f, 8.4f, 0f, 0.40f, -0.75f),
    BACK("Back", 172f, 22f, 7.8f, 0f, 0.55f, 0.05f),
    OVERHEAD("Overhead", 0f, 78f, 7.4f, 0f, 0.05f, -0.40f),
    KEYBOARD_CLOSE("Keyboard", 0f, 44f, 4.1f, 0f, 0.04f, 0.08f),
    HANDS_CLOSE("Hands", 16f, 42f, 3.0f, 0f, 0.12f, 0.22f),
    CINEMATIC("Cinematic", -48f, 18f, 7.4f, 0.05f, 0.48f, -0.45f)
}

/**
 * Discrete camera zoom levels for quickly framing the full piano down to close-up fingers.
 */
enum class PerformanceZoomPreset(
    val label: String,
    val distance: Float
) {
    FULL("Full", 11.4f),
    WIDE("Wide", 8.6f),
    STAGE("Stage", 6.5f),
    CLOSE("Close", 4.3f),
    HANDS("Hands", 2.9f)
}

/**
 * Customizable articulated pianist appearances (procedural rig; GLB asset slot ready).
 */
enum class PianistCharacterPreset(
    val displayName: String,
    val outfitLabel: String,
    val skinRgb: FloatArray,
    val hairRgb: FloatArray,
    val coatRgb: FloatArray,
    val trousersRgb: FloatArray,
    val shoulderScale: Float
) {
    CONCERT_TAILCOAT(
        displayName = "Elena",
        outfitLabel = "Concert Noir Gown",
        skinRgb = floatArrayOf(0.89f, 0.72f, 0.62f),
        hairRgb = floatArrayOf(0.14f, 0.10f, 0.08f),
        coatRgb = floatArrayOf(0.08f, 0.07f, 0.12f),
        trousersRgb = floatArrayOf(0.06f, 0.06f, 0.09f),
        shoulderScale = 0.94f
    ),
    CLASSIC_TUXEDO(
        displayName = "Julian",
        outfitLabel = "Classic Tuxedo",
        skinRgb = floatArrayOf(0.84f, 0.66f, 0.54f),
        hairRgb = floatArrayOf(0.18f, 0.12f, 0.07f),
        coatRgb = floatArrayOf(0.07f, 0.07f, 0.09f),
        trousersRgb = floatArrayOf(0.05f, 0.05f, 0.07f),
        shoulderScale = 1.06f
    ),
    MIDNIGHT_VELVET(
        displayName = "Maya",
        outfitLabel = "Midnight Velvet",
        skinRgb = floatArrayOf(0.62f, 0.42f, 0.30f),
        hairRgb = floatArrayOf(0.06f, 0.05f, 0.06f),
        coatRgb = floatArrayOf(0.22f, 0.12f, 0.32f),
        trousersRgb = floatArrayOf(0.08f, 0.06f, 0.12f),
        shoulderScale = 0.96f
    ),
    CONSERVATORY_IVORY(
        displayName = "Sora",
        outfitLabel = "Ivory Blazer",
        skinRgb = floatArrayOf(0.92f, 0.79f, 0.68f),
        hairRgb = floatArrayOf(0.09f, 0.08f, 0.10f),
        coatRgb = floatArrayOf(0.82f, 0.79f, 0.74f),
        trousersRgb = floatArrayOf(0.12f, 0.12f, 0.15f),
        shoulderScale = 0.98f
    )
}

enum class RenderQualityTier(
    val displayName: String,
    val resolutionScale: Float,
    val drawEnvironmentProps: Boolean,
    val handMeshStride: Int
) {
    LOW("Low", 0.65f, false, 2),
    MEDIUM("Medium", 0.85f, true, 1),
    HIGH("High", 1.0f, true, 1),
    ULTRA("Ultra", 1.0f, true, 1)
}

/**
 * Color palette mode for 3D falling note bars, pressed keys, and rising key glow ribbons.
 */
enum class FallingNoteColorMode(val label: String) {
    HAND_SPLIT("Hands"),
    PITCH_RAINBOW("Notes")
}

internal object NoteRibbonColors {
    // 12 pitch classes (C..B) vibrant concert-friendly RGB hues
    private val PITCH_RGB = arrayOf(
        floatArrayOf(1.00f, 0.36f, 0.42f), // C  Coral
        floatArrayOf(1.00f, 0.52f, 0.24f), // C# Tangerine
        floatArrayOf(1.00f, 0.72f, 0.24f), // D  Amber
        floatArrayOf(0.95f, 0.90f, 0.28f), // D# Gold
        floatArrayOf(0.56f, 0.92f, 0.36f), // E  Lime
        floatArrayOf(0.24f, 0.88f, 0.58f), // F  Emerald
        floatArrayOf(0.20f, 0.84f, 0.84f), // F# Teal
        floatArrayOf(0.30f, 0.70f, 1.00f), // G  Sky
        floatArrayOf(0.46f, 0.52f, 1.00f), // G# Indigo
        floatArrayOf(0.68f, 0.42f, 1.00f), // A  Violet
        floatArrayOf(0.88f, 0.40f, 0.92f), // A# Orchid
        floatArrayOf(1.00f, 0.40f, 0.68f)  // B  Rose
    )

    fun colorFor(midi: Int, isRightHand: Boolean, mode: FallingNoteColorMode): FloatArray {
        return if (mode == FallingNoteColorMode.PITCH_RAINBOW) {
            PITCH_RGB[((midi % 12) + 12) % 12]
        } else {
            if (isRightHand) {
                floatArrayOf(1.00f, 0.78f, 0.30f) // Right hand: Champagne Gold
            } else {
                floatArrayOf(0.44f, 0.66f, 1.00f) // Left hand: Luminous Sapphire
            }
        }
    }
}

data class PerformanceSettings(
    val instrument: PianoInstrumentType = PianoInstrumentType.GRAND_PIANO,
    val finish: PianoFinish = PianoFinish.GLOSSY_EBONY,
    val lidPosition: GrandLidPosition = GrandLidPosition.FULLY_OPEN,
    val environment: PerformanceEnvironmentPreset = PerformanceEnvironmentPreset.CONCERT_HALL,
    val lightingIntensity: Float = 1.0f,
    val backgroundBrightness: Float = 1.0f,
    val character: PianistCharacterPreset = PianistCharacterPreset.CLASSIC_TUXEDO,
    val cameraPreset: PerformanceCameraPreset = PerformanceCameraPreset.FULL_PIANO,
    val autoCameraEnabled: Boolean = false,
    val cameraMovementIntensity: Float = 0.7f,
    val animationIntensity: Float = 1.0f,
    val bodyMovementIntensity: Float = 0.75f,
    val qualityTier: RenderQualityTier = RenderQualityTier.HIGH,
    val showFingerNumbers: Boolean = false,
    val showFallingNotes: Boolean = true,
    val showKeyGlowRibbons: Boolean = true,
    val fallingNoteColorMode: FallingNoteColorMode = FallingNoteColorMode.HAND_SPLIT,
    val showAudience: Boolean = true,
    val audienceDensity: Float = 0.65f,
    val audienceVisibility: Float = 0.85f,
    val audienceApplauseEnabled: Boolean = true,
    val audienceCheerActive: Boolean = false,
    val handSizeScale: Float = 1.12f,
    val showCalibrationDebug: Boolean = false,
    val useGlbModels: Boolean = true
)

data class ExternalAssetAuditEntry(
    val category: String,
    val source: String,
    val license: String,
    val formatNote: String
)

/**
 * Abstraction slot for plugging external rigged GLB/glTF humanoid or piano assets
 * into the 3D Performance Studio without rewriting the MIDI-driven engine.
 */
interface PerformanceAssetProvider {
    val providerName: String
    val isPhotorealisticExternalAsset: Boolean
    val description: String
}

object ProceduralRigAssetProvider : PerformanceAssetProvider {
    override val providerName: String = "Hybrid GLB + Articulated IK Engine"
    override val isPhotorealisticExternalAsset: Boolean = true
    override val description: String =
        "Renders bundled GLB pianos & concert hall interiors alongside an 88-key animated MIDI keyboard and 10-finger IK pianist rig."

    val verifiedExternalSources: List<ExternalAssetAuditEntry> = listOf(
        ExternalAssetAuditEntry("Grand Piano", "grand-piano-v1-lod0.glb (runtime copy)", "Active · 30.2k tris", "Meshopt/KTX2 decoded; lid animates"),
        ExternalAssetAuditEntry("Upright Piano", "upright-piano.glb", "Active · 18.6k tris", "JPEG textured GLB cabinet"),
        ExternalAssetAuditEntry("Concert Hall", "auditorium-hall-interior.glb", "Active · 18.6k tris", "GLB + procedural rear/floor/ceiling patch"),
        ExternalAssetAuditEntry("Theatre Stage", "theatre-stage-and-backstage.glb", "Active · 78.8k tris", "115 nodes; loaded on Theatre preset"),
        ExternalAssetAuditEntry("Human Character", "man-base-character.glb", "Bundled (Inactive)", "262k tris, unrigged T-pose (0 bones)"),
        ExternalAssetAuditEntry("Rigged Character", "whythetrick-character.glb", "Active · 100% Unmodified GLB", "Original meshes/textures used for pianist & seated audience")
    )
}
