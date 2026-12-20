package com.example.account

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class OwnerDashboardSnapshot(
    val verifiedRole: UserRole = UserRole.USER,
    val currentUid: String = "",
    val databaseId: String = "",
    val ownerProvisioned: Boolean = false,
    val users: List<UserCloudProfile> = emptyList(),
    val admins: List<AdminAccountRecord> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val systemConfig: SystemConfigRecord = SystemConfigRecord(),
    val error: String? = null
)

/**
 * Zero-trust repository verifying OWNER > ADMIN > USER strictly against
 * Firebase Auth Custom Claims and server-side Firestore collections
 * (/system_roles and /admin_accounts). Never reads roles from localStorage/SharedPreferences.
 */
class OwnerAdminRepository(private val context: Context) {

    val databaseId: String = context.getString(R.string.firestore_database_id)
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)

    /**
     * Resolves the signed-in user's authoritative role from Firebase ID Token custom claims
     * and server-protected Firestore role records. Never trusts client state.
     */
    suspend fun verifyCurrentUserRole(forceRefreshToken: Boolean = false): UserRole = withContext(Dispatchers.IO) {
        val user = Firebase.auth.currentUser ?: return@withContext UserRole.USER
        try {
            val tokenResult = user.getIdToken(forceRefreshToken).await()
            val claimRole = UserRole.fromCode(tokenResult.claims["role"] as? String)
            if (claimRole == UserRole.OWNER) return@withContext UserRole.OWNER

            val sysDoc = runCatching {
                db.collection("system_roles").document(user.uid).get().await()
            }.getOrNull()
            if (sysDoc?.exists() == true && sysDoc.getString("role") == "OWNER") {
                return@withContext UserRole.OWNER
            }

            if (claimRole == UserRole.ADMIN) return@withContext UserRole.ADMIN

            val adminDoc = runCatching {
                db.collection("admin_accounts").document(user.uid).get().await()
            }.getOrNull()
            if (adminDoc?.exists() == true && adminDoc.getString("role") == "ADMIN") {
                return@withContext UserRole.ADMIN
            }
            UserRole.USER
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logErr("verifyCurrentUserRole", e)
            UserRole.USER
        }
    }

    suspend fun loadDashboardSnapshot(forceRefreshToken: Boolean = false): OwnerDashboardSnapshot = withContext(Dispatchers.IO) {
        val user = Firebase.auth.currentUser
            ?: return@withContext OwnerDashboardSnapshot(databaseId = databaseId)
        val role = verifyCurrentUserRole(forceRefreshToken)
        if (!role.isPrivileged) {
            return@withContext OwnerDashboardSnapshot(
                verifiedRole = UserRole.USER,
                currentUid = user.uid,
                databaseId = databaseId,
                ownerProvisioned = false
            )
        }
        try {
            val users = db.collection("users").limit(200).get().await()
                .documents.mapNotNull { it.toObject(UserCloudProfile::class.java) }
            val admins = db.collection("admin_accounts").limit(100).get().await()
                .documents.mapNotNull { it.toObject(AdminAccountRecord::class.java) }
            val payments = db.collection("payments")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100).get().await()
                .documents.mapNotNull { it.toObject(PaymentRecord::class.java) }
            val logs = db.collection("audit_logs")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(120).get().await()
                .documents.mapNotNull { it.toObject(AuditLogEntry::class.java) }
            val cfg = db.collection("system_config").document("global").get().await()
                .toObject(SystemConfigRecord::class.java) ?: SystemConfigRecord()
            val ownerDocs = runCatching {
                db.collection("system_roles").limit(5).get().await()
            }.getOrNull()

            OwnerDashboardSnapshot(
                verifiedRole = role,
                currentUid = user.uid,
                databaseId = databaseId,
                ownerProvisioned = ownerDocs?.isEmpty == false || role == UserRole.OWNER,
                users = users,
                admins = admins,
                payments = payments,
                auditLogs = logs,
                systemConfig = cfg
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logErr("loadDashboardSnapshot", e)
            OwnerDashboardSnapshot(
                verifiedRole = role,
                currentUid = user.uid,
                databaseId = databaseId,
                error = e.message ?: "Failed to load dashboard data"
            )
        }
    }

    suspend fun grantOrUpdateSubscription(
        target: UserCloudProfile,
        tier: SubscriptionTier,
        status: SubscriptionStatus,
        isLifetime: Boolean,
        expiryEpochMs: Long,
        note: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val actor = Firebase.auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val role = verifyCurrentUserRole()
        if (!role.isPrivileged) {
            return@withContext Result.failure(SecurityException("OWNER or ADMIN role required"))
        }
        try {
            val safeExpiry = if (isLifetime) 0L else expiryEpochMs.coerceAtLeast(0L)
            db.collection("users").document(target.userId)
                .update(
                    mapOf(
                        "subscriptionTier" to tier.code,
                        "subscriptionStatus" to status.code,
                        "isLifetime" to isLifetime,
                        "subscriptionExpiryMs" to safeExpiry,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

            if (role == UserRole.OWNER) {
                db.collection("payments").add(
                    mapOf(
                        "userId" to target.userId,
                        "userEmail" to target.email.take(160),
                        "tier" to tier.code,
                        "amountCents" to 0L,
                        "currency" to "USD",
                        "source" to "OWNER_GRANT",
                        "status" to if (status == SubscriptionStatus.REVOKED) "VOIDED" else "GRANTED",
                        "note" to note.take(200),
                        "grantedBy" to actor.uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            writeAuditLog(
                actorUid = actor.uid,
                actorRole = role,
                action = "UPDATE_SUBSCRIPTION",
                targetUid = target.userId,
                detail = "${tier.code} / ${status.code}${if (isLifetime) " (Lifetime)" else ""} ${note.take(120)}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logErr("grantOrUpdateSubscription", e)
            Result.failure(e)
        }
    }

    suspend fun promoteUserToAdmin(target: UserCloudProfile): Result<Unit> = withContext(Dispatchers.IO) {
        val actor = Firebase.auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val role = verifyCurrentUserRole()
        if (role != UserRole.OWNER) {
            return@withContext Result.failure(SecurityException("Only OWNER can promote Admins"))
        }
        try {
            db.collection("admin_accounts").document(target.userId).set(
                mapOf(
                    "userId" to target.userId,
                    "email" to target.email.take(160),
                    "displayName" to target.displayName.ifBlank { "Admin" }.take(80),
                    "role" to UserRole.ADMIN.code,
                    "permissions" to listOf("MANAGE_USERS", "MANAGE_SUBSCRIPTIONS", "VIEW_AUDIT_LOGS"),
                    "grantedBy" to actor.uid,
                    "grantedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(actor.uid, role, "PROMOTE_ADMIN", target.userId, "Promoted ${target.email} to ADMIN")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logErr("promoteUserToAdmin", e)
            Result.failure(e)
        }
    }

    suspend fun revokeAdminRole(targetUid: String, targetEmail: String): Result<Unit> = withContext(Dispatchers.IO) {
        val actor = Firebase.auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val role = verifyCurrentUserRole()
        if (role != UserRole.OWNER) {
            return@withContext Result.failure(SecurityException("Only OWNER can remove Admins"))
        }
        try {
            db.collection("admin_accounts").document(targetUid).delete().await()
            writeAuditLog(actor.uid, role, "REVOKE_ADMIN", targetUid, "Removed ADMIN role from $targetEmail")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logErr("revokeAdminRole", e)
            Result.failure(e)
        }
    }

    suspend fun updateSystemConfig(cfg: SystemConfigRecord): Result<Unit> = withContext(Dispatchers.IO) {
        val actor = Firebase.auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val role = verifyCurrentUserRole()
        if (role != UserRole.OWNER) {
            return@withContext Result.failure(SecurityException("Only OWNER can update system config"))
        }
        try {
            db.collection("system_config").document("global").set(
                mapOf(
                    "allowNewRegistrations" to cfg.allowNewRegistrations,
                    "maintenanceMode" to cfg.maintenanceMode,
                    "maintenanceMessage" to cfg.maintenanceMessage.take(240),
                    "enable3dPerformanceStudio" to cfg.enable3dPerformanceStudio,
                    "enableExternalOmr" to cfg.enableExternalOmr,
                    "updatedBy" to actor.uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(actor.uid, role, "UPDATE_SYSTEM_CONFIG", "global", "Updated global feature flags")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logErr("updateSystemConfig", e)
            Result.failure(e)
        }
    }

    private suspend fun writeAuditLog(
        actorUid: String,
        actorRole: UserRole,
        action: String,
        targetUid: String,
        detail: String
    ) {
        runCatching {
            db.collection("audit_logs").add(
                mapOf(
                    "actorUid" to actorUid,
                    "actorRole" to actorRole.code,
                    "action" to action.take(80),
                    "targetUid" to targetUid.take(128),
                    "detail" to detail.take(500),
                    "timestamp" to FieldValue.serverTimestamp()
                )
            ).await()
        }.onFailure { logErr("writeAuditLog", it) }
    }

    private fun logErr(op: String, err: Throwable) {
        val ffe = generateSequence(err) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        Log.e("OwnerAdminRepo", "[$op] code=${ffe?.code}: ${err.message}", err)
    }
}
