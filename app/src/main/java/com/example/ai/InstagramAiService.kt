package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.CreatorProfile
import com.example.data.ReelPack
import com.example.data.ReelScene
import com.example.data.ReelStage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerationConfig
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "InstagramAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ProfileAuditResult(
    val auditSummary: String,
    val contentPillars: List<String>,
    val growthOpportunities: List<String>,
    val bestPostingTime: String,
    val recommendedFormat: String
)

class InstagramAiService {

    private val profileAuditSchema = Schema.obj(
        properties = mapOf(
            "auditSummary" to Schema.string(
                description = "Sharp 3-4 sentence Instagram profile and content strategy diagnosis"
            ),
            "contentPillars" to Schema.array(
                items = Schema.string(),
                description = "4 distinct daily Reel content pillars tailored to this creator"
            ),
            "growthOpportunities" to Schema.array(
                items = Schema.string(),
                description = "3-4 specific actionable fixes for hooks, retention, and saves"
            ),
            "bestPostingTime" to Schema.string(
                description = "Recommended daily posting window e.g. '6:30 PM local'"
            ),
            "recommendedFormat" to Schema.string(
                description = "Primary visual Reel format e.g. 'Talking Head + Fast B-Roll'"
            )
        )
    )

    private val sceneSchema = Schema.obj(
        properties = mapOf(
            "timeRange" to Schema.string(description = "Timing e.g. '0:00-0:03'"),
            "shotType" to Schema.string(description = "Camera framing e.g. 'Tight Close-Up'"),
            "onScreenText" to Schema.string(description = "Bold text overlay shown on screen"),
            "direction" to Schema.string(description = "Action and B-roll instruction")
        )
    )

    private val reelItemSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Punchy internal concept title"),
            "pillar" to Schema.string(description = "Matching content pillar name"),
            "formatType" to Schema.string(description = "Visual format e.g. 'POV + Voiceover'"),
            "durationSeconds" to Schema.integer(description = "Target length between 15 and 60"),
            "bestPostTime" to Schema.string(description = "Recommended post time e.g. '6:30 PM'"),
            "audioVibe" to Schema.string(description = "Audio track mood and volume cue"),
            "hookLine" to Schema.string(description = "Exact spoken opening hook for first 3 seconds"),
            "onScreenHookText" to Schema.string(description = "Big cover/opening text overlay (<= 8 words)"),
            "voiceScript" to Schema.string(
                description = "Complete word-for-word spoken teleprompter script with [PAUSE] pacing cues"
            ),
            "scenes" to Schema.array(
                items = sceneSchema,
                description = "3 to 5 sequential shot-by-shot Reel scenes"
            ),
            "caption" to Schema.string(
                description = "Ready-to-paste Instagram caption with hook line, micro-story, and spacing"
            ),
            "hashtags" to Schema.array(
                items = Schema.string(),
                description = "8 to 12 curated Instagram hashtags starting with #"
            ),
            "callToAction" to Schema.string(
                description = "High-engagement save, share, or comment CTA"
            )
        )
    )

    private val reelBatchSchema = Schema.obj(
        properties = mapOf(
            "reels" to Schema.array(
                items = reelItemSchema,
                description = "List of complete ready-made daily Instagram Reels"
            )
        )
    )

    private val systemPrompt = content {
        text(
            "You are an elite Instagram Reels Creative Director and short-form growth strategist. " +
                "Every Reel you produce must feel natural, modern, authentic, and ready to shoot and post immediately—never generic, robotic, or cliché. " +
                "Write crisp 3-second scroll-stopper hooks, human-sounding spoken voiceover scripts with [PAUSE] cues, tight shot lists, and high-retention Instagram captions."
        )
    }

    private fun buildConfig(
        schema: Schema,
        maxTokens: Int,
        level: ThinkingLevel
    ): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = maxTokens
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryAuditModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(profileAuditSchema, 4096, ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackAuditModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(profileAuditSchema, 4096, ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val primaryBatchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(reelBatchSchema, 8192, ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackBatchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(reelBatchSchema, 8192, ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val primaryRefineModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(reelItemSchema, 4096, ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackRefineModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(reelItemSchema, 4096, ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun analyzeInstagramProfile(
        handle: String,
        niche: String,
        targetAudience: String,
        brandVoice: String,
        contentGoal: String,
        bioSummary: String,
        screenshots: List<Bitmap>
    ): ProfileAuditResult {
        val promptContent = content {
            text(
                buildString {
                    appendLine("Analyze this Instagram creator profile and build a concrete daily Reels strategy:")
                    appendLine("- Instagram Handle: $handle")
                    appendLine("- Niche: $niche")
                    appendLine("- Target Audience: ${targetAudience.ifBlank { "Infer the best-fit audience from niche & bio" }}")
                    appendLine("- Brand Voice: $brandVoice")
                    appendLine("- Content Goal: $contentGoal")
                    appendLine("- Bio / Current Content Notes: ${bioSummary.ifBlank { "None provided" }}")
                    if (screenshots.isNotEmpty()) {
                        appendLine("- Attached Screenshots: ${screenshots.size} Instagram profile/insights screenshot(s). Examine visual branding, grid aesthetics, bio clarity, and engagement signals shown.")
                    }
                    appendLine("Return actionable, tailored analysis with 4 strong content pillars and 3-4 specific growth fixes.")
                }
            )
            screenshots.take(3).forEach { bmp ->
                image(bmp)
            }
        }

        val jsonStr = runWithFallback(primaryAuditModel, fallbackAuditModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        check(jsonStr.isNotBlank()) { "AI returned an empty Instagram audit response." }
        val json = JSONObject(jsonStr)
        val pillarsArray = json.optJSONArray("contentPillars")
        val pillars = buildList {
            if (pillarsArray != null) {
                for (i in 0 until pillarsArray.length()) {
                    val item = pillarsArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }.ifEmpty { listOf("Quick Tips", "Behind the Scenes", "Myth Busting", "Storytime") }

        val oppsArray = json.optJSONArray("growthOpportunities")
        val opportunities = buildList {
            if (oppsArray != null) {
                for (i in 0 until oppsArray.length()) {
                    val item = oppsArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        return ProfileAuditResult(
            auditSummary = json.optString("auditSummary").ifBlank {
                "Your profile has a clear niche foundation; tightening your 3-second opening hooks and daily pillar rotation will lift reach and saves."
            },
            contentPillars = pillars,
            growthOpportunities = opportunities,
            bestPostingTime = json.optString("bestPostingTime").ifBlank { "6:30 PM" },
            recommendedFormat = json.optString("recommendedFormat").ifBlank { "Talking Head + B-Roll" }
        )
    }

    suspend fun generateDailyReelBatch(
        profile: CreatorProfile,
        userId: String,
        focusTopic: String,
        dates: List<String>
    ): List<ReelPack> {
        val count = dates.size.coerceIn(1, 5)
        val prompt = buildString {
            appendLine("Generate $count complete, ready-to-shoot and ready-to-post daily Instagram Reel package(s) for this creator:")
            appendLine("- Handle: ${profile.instagramHandle}")
            appendLine("- Niche: ${profile.niche}")
            appendLine("- Target Audience: ${profile.targetAudience}")
            appendLine("- Brand Voice: ${profile.brandVoice}")
            appendLine("- Content Goal: ${profile.contentGoal}")
            appendLine("- Strategy Audit Summary: ${profile.auditSummary}")
            appendLine("- Content Pillars: ${profile.contentPillars.joinToString(", ")}")
            appendLine("- Default Best Posting Time: ${profile.bestPostingTime}")
            appendLine("- Preferred Format: ${profile.recommendedFormat}")
            if (focusTopic.isNotBlank()) {
                appendLine("- Specific Focus / Trend / Product for Today: $focusTopic")
            } else {
                appendLine("- Pick high-performing daily topics rotated across their content pillars.")
            }
            appendLine()
            appendLine("Requirements for EACH Reel:")
            appendLine("1. A scroll-stopping 3-second spoken hook AND short on-screen hook text (<= 8 words).")
            appendLine("2. A complete, natural spoken voiceover script (60-140 words) with [PAUSE] pacing markers.")
            appendLine("3. 3 to 5 clear storyboard scenes with timeRange, shotType, onScreenText, and direction.")
            appendLine("4. Ready-to-paste Instagram caption, strong callToAction, and 8-12 relevant hashtags.")
            appendLine("5. Keep each Reel distinct in angle and format when generating multiple days.")
        }

        val jsonStr = runWithFallback(primaryBatchModel, fallbackBatchModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        check(jsonStr.isNotBlank()) { "AI returned an empty Reel generation response." }
        val root = JSONObject(jsonStr)
        val reelsArray = root.getJSONArray("reels")
        val results = mutableListOf<ReelPack>()

        for (i in 0 until reelsArray.length()) {
            val item = reelsArray.getJSONObject(i)
            val scheduledDate = dates.getOrElse(i) { dates.last() }
            results.add(
                parseReelItem(
                    json = item,
                    userId = userId,
                    profileId = profile.id,
                    scheduledDate = scheduledDate,
                    defaultPostTime = profile.bestPostingTime
                )
            )
        }
        check(results.isNotEmpty()) { "AI did not return any Reel items." }
        return results
    }

    suspend fun refineReel(
        existing: ReelPack,
        instruction: String
    ): ReelPack {
        val prompt = buildString {
            appendLine("Refine this existing Instagram Reel package according to the creator's instruction while keeping the rest cohesive:")
            appendLine("Instruction: $instruction")
            appendLine()
            appendLine("Current Reel:")
            appendLine("- Title: ${existing.title}")
            appendLine("- Pillar: ${existing.pillar}")
            appendLine("- Format: ${existing.formatType}")
            appendLine("- Duration: ${existing.durationSeconds}s")
            appendLine("- Hook Line: ${existing.hookLine}")
            appendLine("- On-Screen Hook: ${existing.onScreenHookText}")
            appendLine("- Voice Script: ${existing.voiceScript}")
            appendLine("- Caption: ${existing.caption}")
            appendLine("- CTA: ${existing.callToAction}")
            appendLine("- Hashtags: ${existing.hashtags.joinToString(" ")}")
        }

        val jsonStr = runWithFallback(primaryRefineModel, fallbackRefineModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        check(jsonStr.isNotBlank()) { "AI returned an empty refinement response." }
        val parsed = parseReelItem(
            json = JSONObject(jsonStr),
            userId = existing.userId,
            profileId = existing.profileId,
            scheduledDate = existing.scheduledDate,
            defaultPostTime = existing.bestPostTime
        )
        return parsed.copy(
            id = existing.id,
            stage = existing.stage,
            createdAt = existing.createdAt
        )
    }

    private fun parseReelItem(
        json: JSONObject,
        userId: String,
        profileId: String,
        scheduledDate: String,
        defaultPostTime: String
    ): ReelPack {
        val scenesJson = json.optJSONArray("scenes")
        val sceneSteps = buildList {
            if (scenesJson != null) {
                for (j in 0 until scenesJson.length()) {
                    val s = scenesJson.optJSONObject(j) ?: continue
                    val scene = ReelScene(
                        timeRange = s.optString("timeRange", "0:00-0:05"),
                        shotType = s.optString("shotType", "Medium Shot"),
                        onScreenText = s.optString("onScreenText", ""),
                        direction = s.optString("direction", "")
                    )
                    add(scene.encode())
                }
            }
        }.ifEmpty {
            listOf(
                ReelScene("0:00-0:03", "Close-Up", json.optString("onScreenHookText"), "Deliver opening hook with high energy").encode(),
                ReelScene("0:03-0:20", "B-Roll Cutaway", "Key Steps", "Demonstrate core takeaway visually").encode(),
                ReelScene("0:20-0:30", "Direct-to-Camera", "Save & Follow", "Deliver CTA clearly").encode()
            )
        }

        val tagsJson = json.optJSONArray("hashtags")
        val hashtags = buildList {
            if (tagsJson != null) {
                for (j in 0 until tagsJson.length()) {
                    val rawTag = tagsJson.optString(j).trim().replace(" ", "")
                    if (rawTag.isNotEmpty()) {
                        add(if (rawTag.startsWith("#")) rawTag else "#$rawTag")
                    }
                }
            }
        }

        return ReelPack(
            userId = userId,
            profileId = profileId,
            scheduledDate = scheduledDate,
            title = json.optString("title").ifBlank { "Daily Reel Idea" },
            pillar = json.optString("pillar").ifBlank { "Creator Growth" },
            formatType = json.optString("formatType").ifBlank { "Voiceover + B-Roll" },
            durationSeconds = json.optLong("durationSeconds", 30L).coerceIn(10L, 120L),
            bestPostTime = json.optString("bestPostTime").ifBlank { defaultPostTime },
            audioVibe = json.optString("audioVibe").ifBlank { "Upbeat minimal beat at 15% under clear vocal" },
            hookLine = json.optString("hookLine").ifBlank { "Here is the one shift that changes your results today." },
            onScreenHookText = json.optString("onScreenHookText").ifBlank { "Try This Today" },
            voiceScript = json.optString("voiceScript").ifBlank { json.optString("hookLine") },
            sceneSteps = sceneSteps,
            caption = json.optString("caption").ifBlank { "Save this for your next post." },
            hashtags = hashtags,
            callToAction = json.optString("callToAction").ifBlank { "Save this Reel and share it with a friend." },
            stage = ReelStage.READY.name
        )
    }
}
