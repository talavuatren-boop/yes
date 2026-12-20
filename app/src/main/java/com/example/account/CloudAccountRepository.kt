package com.example.account

import android.content.Context
import android.util.Log
import com.example.R
import com.example.music.model.ScoreDocument
import com.example.music.xml.MusicXmlSerializer
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class CloudAccountRepository(context: Context) {

    private val db: FirebaseFirestore =
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

    private fun currentUid(): String? = Firebase.auth.currentUser?.uid

    fun observeProfile(uid: String?): Flow<UserCloudProfile?> {
        if (uid.isNullOrBlank()) return flowOf(null)
        return db.collection("users").document(uid)
            .snapshots()
            .map { snapshot -> snapshot.toObject(UserCloudProfile::class.java) }
            .catch { err ->
                if (err is CancellationException) throw err
                handleFirestoreError("observeProfile(users/$uid)", err)
                emit(null)
            }
    }

    fun observeCloudScores(uid: String?): Flow<List<UserCloudScore>> {
        if (uid.isNullOrBlank()) return flowOf(emptyList())
        return db.collection("users").document(uid)
            .collection("scores")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(40)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { it.toObject(UserCloudScore::class.java) }
            }
            .catch { err ->
                if (err is CancellationException) throw err
                handleFirestoreError("observeCloudScores(users/$uid/scores)", err)
                emit(emptyList())
            }
    }

    suspend fun ensureUserProfile(
        email: String,
        displayName: String,
        guiMode: String,
        handSkin: String
    ): Result<UserCloudProfile> = withContext(Dispatchers.IO) {
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val docRef = db.collection("users").document(uid)
        try {
            val existing = docRef.get().await()
            val safeName = displayName.ifBlank { "Pianist" }.take(80)
            val safeEmail = email.take(160)
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "email" to safeEmail,
                    "displayName" to safeName,
                    "subscriptionTier" to SubscriptionTier.FREE.code,
                    "subscriptionStatus" to SubscriptionStatus.ACTIVE.name,
                    "isLifetime" to false,
                    "subscriptionExpiryMs" to 0L,
                    "monthlyAiTranscriptions" to 0,
                    "preferredGuiMode" to guiMode,
                    "preferredHandSkin" to handSkin,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                val created = docRef.get().await().toObject(UserCloudProfile::class.java)
                    ?: UserCloudProfile(
                        id = uid,
                        userId = uid,
                        email = safeEmail,
                        displayName = safeName,
                        subscriptionTier = SubscriptionTier.FREE.code,
                        preferredGuiMode = guiMode,
                        preferredHandSkin = handSkin
                    )
                Result.success(created)
            } else {
                val currentProfile = existing.toObject(UserCloudProfile::class.java)
                val updates = mapOf(
                    "email" to safeEmail,
                    "displayName" to safeName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
                Result.success(
                    (currentProfile ?: UserCloudProfile(userId = uid)).copy(
                        email = safeEmail,
                        displayName = safeName
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError("ensureUserProfile(users/$uid)", e)
            Result.failure(e)
        }
    }

    suspend fun updateSubscriptionTier(tier: SubscriptionTier): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Guest plan updated locally"))
        try {
            db.collection("users").document(uid)
                .update(
                    mapOf(
                        "subscriptionTier" to tier.code,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError("updateSubscriptionTier(users/$uid)", e)
            Result.failure(e)
        }
    }

    suspend fun updateAppearanceSync(guiMode: String, handSkin: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val uid = currentUid() ?: return@withContext Result.success(Unit)
            try {
                db.collection("users").document(uid)
                    .update(
                        mapOf(
                            "preferredGuiMode" to guiMode,
                            "preferredHandSkin" to handSkin,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError("updateAppearanceSync(users/$uid)", e)
                Result.failure(e)
            }
        }

    suspend fun incrementMonthlyTranscriptions(): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUid() ?: return@withContext Result.success(Unit)
        try {
            db.collection("users").document(uid)
                .update(
                    mapOf(
                        "monthlyAiTranscriptions" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError("incrementMonthlyTranscriptions(users/$uid)", e)
            Result.failure(e)
        }
    }

    suspend fun syncScoreToCloud(score: ScoreDocument): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Sign in with Google to cloud-sync scores."))
        val safeId = score.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80).ifBlank { "score_item" }
        val docRef = db.collection("users").document(uid).collection("scores").document(safeId)
        try {
            val xml = MusicXmlSerializer.serialize(score).take(495_000)
            val existing = docRef.get().await()
            val common = mapOf(
                "userId" to uid,
                "scoreId" to safeId,
                "title" to score.title.ifBlank { "Untitled Score" }.take(140),
                "composer" to score.composer.take(100),
                "keyName" to score.keySignature.displayName.ifBlank { "C Major" }.take(30),
                "timeSignature" to score.timeSignature.displayName.ifBlank { "4/4" }.take(12),
                "tempoBpm" to score.tempoBpm.coerceIn(20, 300),
                "measureCount" to score.measures.size.coerceIn(0, 2000),
                "aiArrangement" to score.isAiArrangement,
                "sourceProvenance" to score.sourceProvenance.ifBlank { "Original" }.take(80),
                "musicXmlContent" to xml.ifBlank { "<score-partwise/>" },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!existing.exists()) {
                docRef.set(common + ("createdAt" to FieldValue.serverTimestamp())).await()
            } else {
                docRef.update(common).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError("syncScoreToCloud(users/$uid/scores/$safeId)", e)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudScore(scoreId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        try {
            db.collection("users").document(uid).collection("scores").document(scoreId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError("deleteCloudScore(users/$uid/scores/$scoreId)", e)
            Result.failure(e)
        }
    }

    private fun handleFirestoreError(op: String, err: Throwable) {
        val ffe = generateSequence(err) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        val msg = "Firestore Error [$op] code=${ffe?.code}: ${err.message}"
        Log.e("CloudAccountRepo", msg, err)
    }
}
