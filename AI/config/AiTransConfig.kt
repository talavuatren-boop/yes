package ai.config

/**
 * Centralized runtime configuration for the AI Trans engine.
 * Self-hosted backend prioritizes Audiveris 5.11.0 (AGPL-3.0), with optional homr (photos)
 * and oemer (MIT). Zero paid APIs or hardcoded credentials.
 */
data class AiTransConfig(
    val omrBackendUrl: String = "",
    val enableExternalOmr: Boolean = true,
    val enableOptionalHomr: Boolean = true,
    val enableOptionalOemer: Boolean = false,
    val enableExperimentalClarityOmr: Boolean = false,
    val enableAsyncSubmitPoll: Boolean = true,
    val enableVectorPdfDirectParse: Boolean = true,
    val enableVideoSheetCrossCheck: Boolean = true,
    val maxPdfPages: Int = 24,
    val vectorPdfTargetWidthPx: Int = 2400,
    val scannedPdfTargetWidthPx: Int = 2000,
    val audioSampleRateHz: Int = 22050,
    val audioMaxDurationSec: Double = 180.0,
    val confidenceUncertainThreshold: Float = 0.72f,
    val httpConnectTimeoutMs: Int = 10_000,
    val httpReadTimeoutMs: Int = 390_000,
    val httpPollIntervalMs: Long = 2_000L,
    val httpJobMaxWaitMs: Long = 420_000L
) {
    val isExternalBackendConfigured: Boolean
        get() = enableExternalOmr && (
            omrBackendUrl.trim().startsWith("http://") || omrBackendUrl.trim().startsWith("https://")
        )
}
