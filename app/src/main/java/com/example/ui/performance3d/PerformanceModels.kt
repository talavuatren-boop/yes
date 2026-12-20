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
        displayName = "Dark Studio",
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
        displayName = "Luxury Room",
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
    FULL_PIANO("Full Piano", 34f, 24f, 10.6f, 0f, 0.25f, -1.05f),
    THREE_QUARTER("3/4 View", 36f, 22f, 7.6f, 0f, 0.42f, -0.55f),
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

data class PerformanceSettings(
    val instrument: PianoInstrumentType = PianoInstrumentType.GRAND_PIANO,
    val finish: PianoFinish = PianoFinish.GLOSSY_EBONY,
    val lidPosition: GrandLidPosition = GrandLidPosition.FULLY_OPEN,
    val environment: PerformanceEnvironmentPreset = PerformanceEnvironmentPreset.DARK_STUDIO,
    val lightingIntensity: Float = 1.0f,
    val backgroundBrightness: Float = 1.0f,
    val character: PianistCharacterPreset = PianistCharacterPreset.CLASSIC_TUXEDO,
    val cameraPreset: PerformanceCameraPreset = PerformanceCameraPreset.FULL_PIANO,
    val autoCameraEnabled: Boolean = false,
    val cameraMovementIntensity: Float = 0.7f,
    val animationIntensity: Float = 1.0f,
    val bodyMovementIntensity: Float = 0.75f,
    val qualityTier: RenderQualityTier = RenderQualityTier.HIGH,
    val showFingerNumbers: Boolean = false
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
    override val providerName: String = "Procedural Articulated 3D Rig"
    override val isPhotorealisticExternalAsset: Boolean = false
    override val description: String =
        "Real-time OpenGL ES 3.0 articulated pianist & piano geometry with 10-finger IK. GLB/glTF slot ready for external scanned assets."
}
