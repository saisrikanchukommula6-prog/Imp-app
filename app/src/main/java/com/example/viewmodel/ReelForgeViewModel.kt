package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.InstagramAiService
import com.example.data.CreatorProfile
import com.example.data.ReelPack
import com.example.data.ReelRepository
import com.example.data.ReelStage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private const val TAG = "ReelForgeVM"
private const val STOP_TIMEOUT_MILLIS = 5000L

sealed interface StreamUiState<out T> {
    data object Loading : StreamUiState<Nothing>
    data class Success<T>(val data: T) : StreamUiState<T>
    data class Error(val message: String) : StreamUiState<Nothing>
}

sealed interface AiWorkState {
    data object Idle : AiWorkState
    data class Working(val statusLabel: String) : AiWorkState
    data class Success(val message: String) : AiWorkState
    data class Error(val message: String) : AiWorkState
}

class ReelForgeViewModel(
    private val repository: ReelRepository,
    private val aiService: InstagramAiService,
    private val currentUserId: String
) : ViewModel() {

    val profilesState: StateFlow<StreamUiState<List<CreatorProfile>>> =
        repository.observeProfiles(currentUserId)
            .map<List<CreatorProfile>, StreamUiState<List<CreatorProfile>>> {
                StreamUiState.Success(it)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing creator profiles", rootError)
                emit(StreamUiState.Error(rootError.localizedMessage ?: "Failed to load profiles"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = StreamUiState.Loading
            )

    val reelsState: StateFlow<StreamUiState<List<ReelPack>>> =
        repository.observeReels(currentUserId)
            .map<List<ReelPack>, StreamUiState<List<ReelPack>>> {
                StreamUiState.Success(it)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing reel packs", rootError)
                emit(StreamUiState.Error(rootError.localizedMessage ?: "Failed to load Reels"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = StreamUiState.Loading
            )

    private val _aiWorkState = MutableStateFlow<AiWorkState>(AiWorkState.Idle)
    val aiWorkState: StateFlow<AiWorkState> = _aiWorkState.asStateFlow()

    fun clearWorkMessage() {
        if (_aiWorkState.value !is AiWorkState.Working) {
            _aiWorkState.value = AiWorkState.Idle
        }
    }

    fun analyzeAndSaveProfile(
        context: Context,
        existingProfileId: String?,
        handle: String,
        niche: String,
        targetAudience: String,
        brandVoice: String,
        contentGoal: String,
        bioSummary: String,
        screenshotUris: List<Uri>,
        onCompleted: (String) -> Unit = {}
    ) {
        val cleanHandle = handle.trim().let { if (it.startsWith("@")) it else "@$it" }
        if (cleanHandle.length < 2 || niche.isBlank()) {
            _aiWorkState.value = AiWorkState.Error("Please enter your Instagram handle and niche.")
            return
        }

        viewModelScope.launch {
            _aiWorkState.value = AiWorkState.Working("Analyzing Instagram profile & visual cues...")
            try {
                val bitmaps = decodeScaledBitmaps(context.applicationContext, screenshotUris)
                val audit = aiService.analyzeInstagramProfile(
                    handle = cleanHandle,
                    niche = niche.trim(),
                    targetAudience = targetAudience.trim(),
                    brandVoice = brandVoice.trim(),
                    contentGoal = contentGoal.trim(),
                    bioSummary = bioSummary.trim(),
                    screenshots = bitmaps
                )

                val profile = CreatorProfile(
                    id = existingProfileId.orEmpty(),
                    userId = currentUserId,
                    instagramHandle = cleanHandle,
                    niche = niche.trim(),
                    targetAudience = targetAudience.trim(),
                    brandVoice = brandVoice.trim(),
                    contentGoal = contentGoal.trim(),
                    bioSummary = bioSummary.trim(),
                    auditSummary = audit.auditSummary,
                    contentPillars = audit.contentPillars,
                    growthOpportunities = audit.growthOpportunities,
                    bestPostingTime = audit.bestPostingTime,
                    recommendedFormat = audit.recommendedFormat
                )

                val saveResult = repository.saveProfile(
                    userId = currentUserId,
                    profile = profile,
                    existingProfileId = existingProfileId
                )
                saveResult.fold(
                    onSuccess = { savedId ->
                        _aiWorkState.value = AiWorkState.Success(
                            "Instagram audit complete! Ready to generate daily Reels for $cleanHandle."
                        )
                        onCompleted(savedId)
                    },
                    onFailure = { err ->
                        _aiWorkState.value = AiWorkState.Error(
                            err.localizedMessage ?: "Could not save Instagram profile."
                        )
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Instagram analysis timed out", e)
                _aiWorkState.value = AiWorkState.Error("Analysis timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Instagram analysis failed", e)
                _aiWorkState.value = AiWorkState.Error(
                    e.localizedMessage ?: "Failed to analyze Instagram profile."
                )
            }
        }
    }

    fun generateReels(
        profile: CreatorProfile,
        focusTopic: String,
        dayCount: Int,
        onGenerated: (String?) -> Unit = {}
    ) {
        if (profile.id.isBlank()) {
            _aiWorkState.value = AiWorkState.Error("Analyze and save your Instagram profile first.")
            return
        }
        val clampedCount = dayCount.coerceIn(1, 3)
        val dates = upcomingDateStrings(clampedCount)

        viewModelScope.launch {
            _aiWorkState.value = AiWorkState.Working(
                if (clampedCount == 1) {
                    "Crafting today's ready-made Reel, voice script & caption..."
                } else {
                    "Building your $clampedCount-day ready-made Reel batch..."
                }
            )
            try {
                val generated = aiService.generateDailyReelBatch(
                    profile = profile,
                    userId = currentUserId,
                    focusTopic = focusTopic.trim(),
                    dates = dates
                )
                val saveResult = repository.createReelPacks(currentUserId, generated)
                saveResult.fold(
                    onSuccess = { ids ->
                        _aiWorkState.value = AiWorkState.Success(
                            if (ids.size == 1) {
                                "Today's ready-made Reel is prepped!"
                            } else {
                                "${ids.size} daily Reels added to your schedule!"
                            }
                        )
                        onGenerated(ids.firstOrNull())
                    },
                    onFailure = { err ->
                        _aiWorkState.value = AiWorkState.Error(
                            err.localizedMessage ?: "Generated Reels could not be saved."
                        )
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Reel generation timed out", e)
                _aiWorkState.value = AiWorkState.Error("Generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Reel generation failed", e)
                _aiWorkState.value = AiWorkState.Error(
                    e.localizedMessage ?: "Failed to generate Reel pack."
                )
            }
        }
    }

    fun refineReel(reel: ReelPack, instruction: String) {
        if (instruction.isBlank()) return
        viewModelScope.launch {
            _aiWorkState.value = AiWorkState.Working("Refining Reel script & caption...")
            try {
                val updated = aiService.refineReel(reel, instruction.trim())
                val saveResult = repository.updateReelContent(currentUserId, updated)
                saveResult.fold(
                    onSuccess = {
                        _aiWorkState.value = AiWorkState.Success("Reel updated with your refinement.")
                    },
                    onFailure = { err ->
                        _aiWorkState.value = AiWorkState.Error(
                            err.localizedMessage ?: "Could not save refined Reel."
                        )
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Reel refinement timed out", e)
                _aiWorkState.value = AiWorkState.Error("Refinement timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Reel refinement failed", e)
                _aiWorkState.value = AiWorkState.Error(
                    e.localizedMessage ?: "Failed to refine Reel."
                )
            }
        }
    }

    fun updateReelStage(reelId: String, stage: ReelStage) {
        viewModelScope.launch {
            val result = repository.updateReelStage(currentUserId, reelId, stage)
            result.onFailure { err ->
                _aiWorkState.value = AiWorkState.Error(
                    err.localizedMessage ?: "Failed to update Reel status."
                )
            }
        }
    }

    fun deleteReel(reelId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.deleteReel(currentUserId, reelId)
            result.fold(
                onSuccess = {
                    _aiWorkState.value = AiWorkState.Success("Reel removed.")
                    onDeleted()
                },
                onFailure = { err ->
                    _aiWorkState.value = AiWorkState.Error(
                        err.localizedMessage ?: "Failed to delete Reel."
                    )
                }
            )
        }
    }

    private suspend fun decodeScaledBitmaps(
        context: Context,
        uris: List<Uri>
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        uris.take(3).mapNotNull { uri ->
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                var sampleSize = 1
                while (maxDim / sampleSize > 1024) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to decode screenshot URI $uri", e)
                null
            }
        }
    }

    companion object {
        fun todayDateString(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            return fmt.format(Calendar.getInstance().time)
        }

        fun upcomingDateStrings(count: Int): List<String> {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val cal = Calendar.getInstance()
            return List(count) { idx ->
                if (idx > 0) cal.add(Calendar.DAY_OF_YEAR, 1)
                fmt.format(cal.time)
            }
        }
    }
}
