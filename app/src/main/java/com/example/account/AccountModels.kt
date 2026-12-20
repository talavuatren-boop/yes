package com.example.account

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class SubscriptionTier(
    val code: String,
    val displayName: String,
    val priceLabel: String,
    val badge: String,
    val aiQuotaLabel: String,
    val highlights: List<String>,
    val supportsStemSeparation: Boolean,
    val supportsVideoFrameAi: Boolean,
    val supportsAutoArrangement: Boolean,
    val supportsCloudSync: Boolean
) {
    FREE(
        code = "FREE",
        displayName = "Free",
        priceLabel = "$0 / mo",
        badge = "Starter",
        aiQuotaLabel = "5 AI transcriptions / mo",
        highlights = listOf(
            "12 bundled classical scores + MusicXML/MIDI",
            "3D Virtual Hands & Waterfall Player",
            "5 monthly AI Sheet/Audio transcriptions",
            "Guest & Google local-first studio access"
        ),
        supportsStemSeparation = false,
        supportsVideoFrameAi = false,
        supportsAutoArrangement = false,
        supportsCloudSync = false
    ),
    BASIC(
        code = "BASIC",
        displayName = "Basic",
        priceLabel = "$4.99 / mo",
        badge = "Essential",
        aiQuotaLabel = "30 AI transcriptions / mo",
        highlights = listOf(
            "30 monthly AI Sheet & Audio transcriptions",
            "Bar accidental persistence & double-accidental OMR",
            "Clean PDF, MusicXML & MIDI exports",
            "Cloud profile & score backup (up to 25 scores)"
        ),
        supportsStemSeparation = false,
        supportsVideoFrameAi = true,
        supportsAutoArrangement = false,
        supportsCloudSync = true
    ),
    PRO(
        code = "PRO",
        displayName = "Pro",
        priceLabel = "$11.99 / mo",
        badge = "Most Popular",
        aiQuotaLabel = "Unlimited Audio/Video/Sheet AI",
        highlights = listOf(
            "Unlimited PDF, Image, Audio & Video-to-Sheet AI",
            "Frame-by-frame Video keyboard motion detection",
            "Stereo Vocal & Piano Stem Separation",
            "Automatic LH/RH Arrangement + Cloud Sync"
        ),
        supportsStemSeparation = true,
        supportsVideoFrameAi = true,
        supportsAutoArrangement = true,
        supportsCloudSync = true
    ),
    ULTRA(
        code = "ULTRA",
        displayName = "Ultra",
        priceLabel = "$19.99 / mo",
        badge = "Conservatory",
        aiQuotaLabel = "Unlimited + Priority Multi-Engine",
        highlights = listOf(
            "Everything in Pro with priority studio engine",
            "Unlimited cloud score vault & arrangement versions",
            "All 3D Concert Hand skins + custom particle stages",
            "Full uncertain-note inspector & multi-voice tools"
        ),
        supportsStemSeparation = true,
        supportsVideoFrameAi = true,
        supportsAutoArrangement = true,
        supportsCloudSync = true
    );

    companion object {
        fun fromCode(raw: String?): SubscriptionTier =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: FREE
    }
}

sealed interface AuthSessionState {
    data object Guest : AuthSessionState
    data class SignedIn(
        val uid: String,
        val email: String,
        val displayName: String,
        val photoUrl: String?
    ) : AuthSessionState
}

enum class UserRole(val code: String, val displayName: String) {
    USER("USER", "User"),
    ADMIN("ADMIN", "Admin"),
    OWNER("OWNER", "Owner");

    val isPrivileged: Boolean get() = this == ADMIN || this == OWNER

    companion object {
        fun fromCode(raw: String?): UserRole = when (raw?.uppercase()?.trim()) {
            "OWNER" -> OWNER
            "ADMIN" -> ADMIN
            else -> USER
        }
    }
}

enum class SubscriptionStatus(val code: String, val displayName: String) {
    ACTIVE("ACTIVE", "Active"),
    SUSPENDED("SUSPENDED", "Suspended"),
    REVOKED("REVOKED", "Revoked"),
    EXPIRED("EXPIRED", "Expired");

    companion object {
        fun fromCode(raw: String?): SubscriptionStatus =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

@Keep
@IgnoreExtraProperties
data class UserCloudProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "Pianist",
    val subscriptionTier: String = SubscriptionTier.FREE.code,
    val subscriptionStatus: String = SubscriptionStatus.ACTIVE.code,
    val subscriptionExpiryMs: Long = 0L,
    val isLifetime: Boolean = false,
    val monthlyAiTranscriptions: Int = 0,
    val preferredGuiMode: String = "LUXURY_NOIR",
    val preferredHandSkin: String = "STUDIO_3D",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminAccountRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = UserRole.ADMIN.code,
    val permissions: List<String> = emptyList(),
    val grantedBy: String = "",
    @ServerTimestamp val grantedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PaymentRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val tier: String = SubscriptionTier.FREE.code,
    val amountCents: Long = 0L,
    val currency: String = "USD",
    val source: String = "OWNER_GRANT",
    val status: String = "GRANTED",
    val note: String = "",
    val grantedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val actorRole: String = UserRole.OWNER.code,
    val action: String = "",
    val targetUid: String = "",
    val detail: String = "",
    @ServerTimestamp val timestamp: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SystemConfigRecord(
    val allowNewRegistrations: Boolean = true,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "",
    val enable3dPerformanceStudio: Boolean = true,
    val enableExternalOmr: Boolean = true,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserCloudScore(
    @DocumentId val id: String = "",
    val userId: String = "",
    val scoreId: String = "",
    val title: String = "",
    val composer: String = "",
    val keyName: String = "C Major",
    val timeSignature: String = "4/4",
    val tempoBpm: Int = 120,
    val measureCount: Int = 0,
    val aiArrangement: Boolean = false,
    val sourceProvenance: String = "Original",
    val musicXmlContent: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
