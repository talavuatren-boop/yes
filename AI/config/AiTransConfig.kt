package ai.config

/**
 * Centralized runtime configuration for the independent AI Trans engine.
 * External OMR backends (oemer, Audiveris, Clarity-OMR) are strictly optional,
 * self-hosted HTTP workers — zero paid APIs or hardcoded credentials.
 */
data class AiTransConfig(
    val omrBackendUrl: String = "",
    val enableExternalOmr: Boolean = true,
    val enableVectorPdfDirectParse: Boolean = true,
    val enableVideoSheetCrossCheck: Boolean = true,
    val maxPdfPages: Int = 24,
    val vectorPdfTargetWidthPx: Int = 2400,
    val scannedPdfTargetWidthPx: Int = 2000,
    val audioSampleRateHz: Int = 22050,
    val audioMaxDurationSec: Double = 180.0,
    val confidenceUncertainThreshold: Float = 0.72f,
    val httpConnectTimeoutMs: Int = 6_000,
    val httpReadTimeoutMs: Int = 90_000
) {
    val isExternalBackendConfigured: Boolean
        get() = enableExternalOmr && omrBackendUrl.trim().startsWith("http")
}
