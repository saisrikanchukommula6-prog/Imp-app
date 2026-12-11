package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ReelRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user operation." }
        }
        return uid
    }

    fun observeProfiles(userId: String): Flow<List<CreatorProfile>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/creator_profiles"
        emitAll(
            db.collection("users").document(uid).collection("creator_profiles")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CreatorProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeReels(userId: String): Flow<List<ReelPack>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/reel_packs"
        emitAll(
            db.collection("users").document(uid).collection("reel_packs")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ReelPack::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<ReelPack> { it.scheduledDate }
                            .thenByDescending { it.createdAt?.seconds ?: 0L }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveProfile(
        userId: String,
        profile: CreatorProfile,
        existingProfileId: String? = null
    ): Result<String> {
        var docPath = "users/$userId/creator_profiles"
        return try {
            val uid = requireUserId(userId)
            require(profile.instagramHandle.isNotBlank()) { "Instagram handle is required." }
            require(profile.niche.isNotBlank()) { "Content niche is required." }

            val collection = db.collection("users").document(uid).collection("creator_profiles")
            if (!existingProfileId.isNullOrBlank()) {
                val docRef = collection.document(existingProfileId)
                docPath = docRef.path
                docRef.update(profile.toUpdateMap()).await()
                Result.success(existingProfileId)
            } else {
                val docRef = collection.document()
                docPath = docRef.path
                docRef.set(profile.toCreateMap(uid)).await()
                Result.success(docRef.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (existingProfileId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE,
                docPath
            )
            Result.failure(e)
        }
    }

    suspend fun createReelPacks(userId: String, reels: List<ReelPack>): Result<List<String>> {
        var docPath = "users/$userId/reel_packs"
        return try {
            val uid = requireUserId(userId)
            require(reels.isNotEmpty()) { "At least one ReelPack is required." }
            val collection = db.collection("users").document(uid).collection("reel_packs")
            val batch = db.batch()
            val createdIds = mutableListOf<String>()
            reels.forEach { reel ->
                require(reel.profileId.isNotBlank()) { "Profile ID is required." }
                require(reel.title.isNotBlank()) { "Reel title is required." }
                require(reel.voiceScript.isNotBlank()) { "Voice script is required." }
                require(reel.caption.isNotBlank()) { "Caption is required." }
                val docRef = collection.document()
                docPath = docRef.path
                createdIds.add(docRef.id)
                batch.set(docRef, reel.toCreateMap(uid))
            }
            batch.commit().await()
            Result.success(createdIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateReelStage(
        userId: String,
        reelId: String,
        newStage: ReelStage,
        scheduledDate: String? = null
    ): Result<Unit> {
        var docPath = "users/$userId/reel_packs/$reelId"
        return try {
            val uid = requireUserId(userId)
            require(reelId.isNotBlank()) { "Reel ID must not be blank." }
            val docRef = db.collection("users").document(uid).collection("reel_packs").document(reelId)
            docPath = docRef.path
            val payload = mutableMapOf<String, Any>(
                "stage" to newStage.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!scheduledDate.isNullOrBlank()) {
                payload["scheduledDate"] = scheduledDate.trim().take(40)
            }
            docRef.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateReelContent(userId: String, reel: ReelPack): Result<Unit> {
        var docPath = "users/$userId/reel_packs/${reel.id}"
        return try {
            val uid = requireUserId(userId)
            require(reel.id.isNotBlank()) { "Reel ID must not be blank." }
            require(reel.title.isNotBlank()) { "Title must not be blank." }
            require(reel.voiceScript.isNotBlank()) { "Voice script must not be blank." }
            val docRef = db.collection("users").document(uid).collection("reel_packs").document(reel.id)
            docPath = docRef.path
            docRef.update(reel.toContentUpdateMap()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReel(userId: String, reelId: String): Result<Unit> {
        var docPath = "users/$userId/reel_packs/$reelId"
        return try {
            val uid = requireUserId(userId)
            require(reelId.isNotBlank()) { "Reel ID must not be blank." }
            val docRef = db.collection("users").document(uid).collection("reel_packs").document(reelId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
