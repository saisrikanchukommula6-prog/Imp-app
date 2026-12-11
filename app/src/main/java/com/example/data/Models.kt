package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class ReelStage(val label: String) {
    DRAFT("Draft"),
    READY("Ready to Post"),
    POSTED("Posted");

    companion object {
        fun fromRaw(raw: String): ReelStage =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DRAFT
    }
}

data class ReelScene(
    val timeRange: String,
    val shotType: String,
    val onScreenText: String,
    val direction: String
) {
    fun encode(): String {
        val clean = { s: String -> s.replace("|", "/").trim() }
        return listOf(
            clean(timeRange),
            clean(shotType),
            clean(onScreenText),
            clean(direction)
        ).joinToString(" | ")
    }

    companion object {
        fun decode(raw: String): ReelScene {
            val parts = raw.split("|").map { it.trim() }
            return when {
                parts.size >= 4 -> ReelScene(
                    timeRange = parts[0],
                    shotType = parts[1],
                    onScreenText = parts[2].removePrefix("On-screen:").trim(),
                    direction = parts.drop(3).joinToString(" • ")
                )
                parts.size == 3 -> ReelScene(
                    timeRange = parts[0],
                    shotType = parts[1],
                    onScreenText = "",
                    direction = parts[2]
                )
                else -> ReelScene(
                    timeRange = "Scene",
                    shotType = "Clip",
                    onScreenText = "",
                    direction = raw
                )
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CreatorProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val instagramHandle: String = "",
    val niche: String = "",
    val targetAudience: String = "",
    val brandVoice: String = "Energetic & Practical",
    val contentGoal: String = "Daily Growth & Saves",
    val bioSummary: String = "",
    val auditSummary: String = "",
    val contentPillars: List<String> = emptyList(),
    val growthOpportunities: List<String> = emptyList(),
    val bestPostingTime: String = "6:30 PM",
    val recommendedFormat: String = "Talking Head + Fast B-Roll",
    @ServerTimestampCompat val createdAt: Timestamp? = null,
    @ServerTimestampCompat val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "instagramHandle" to instagramHandle.trim().take(80),
        "niche" to niche.trim().take(160),
        "targetAudience" to targetAudience.trim().take(400),
        "brandVoice" to brandVoice.trim().take(100),
        "contentGoal" to contentGoal.trim().take(100),
        "bioSummary" to bioSummary.trim().take(800),
        "auditSummary" to auditSummary.trim().take(4000),
        "contentPillars" to contentPillars.map { it.trim() }.filter { it.isNotEmpty() }.take(10),
        "growthOpportunities" to growthOpportunities.map { it.trim() }.filter { it.isNotEmpty() }.take(10),
        "bestPostingTime" to bestPostingTime.trim().take(100),
        "recommendedFormat" to recommendedFormat.trim().take(200),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun toUpdateMap(): Map<String, Any> = mapOf(
        "instagramHandle" to instagramHandle.trim().take(80),
        "niche" to niche.trim().take(160),
        "targetAudience" to targetAudience.trim().take(400),
        "brandVoice" to brandVoice.trim().take(100),
        "contentGoal" to contentGoal.trim().take(100),
        "bioSummary" to bioSummary.trim().take(800),
        "auditSummary" to auditSummary.trim().take(4000),
        "contentPillars" to contentPillars.map { it.trim() }.filter { it.isNotEmpty() }.take(10),
        "growthOpportunities" to growthOpportunities.map { it.trim() }.filter { it.isNotEmpty() }.take(10),
        "bestPostingTime" to bestPostingTime.trim().take(100),
        "recommendedFormat" to recommendedFormat.trim().take(200),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

typealias ServerTimestampCompat = com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class ReelPack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val profileId: String = "",
    val scheduledDate: String = "",
    val title: String = "",
    val pillar: String = "",
    val formatType: String = "",
    val durationSeconds: Long = 30L,
    val bestPostTime: String = "6:30 PM",
    val audioVibe: String = "",
    val hookLine: String = "",
    val onScreenHookText: String = "",
    val voiceScript: String = "",
    val sceneSteps: List<String> = emptyList(),
    val caption: String = "",
    val hashtags: List<String> = emptyList(),
    val callToAction: String = "",
    val stage: String = ReelStage.READY.name,
    @ServerTimestampCompat val createdAt: Timestamp? = null,
    @ServerTimestampCompat val updatedAt: Timestamp? = null
) {
    fun resolvedStage(): ReelStage = ReelStage.fromRaw(stage)

    fun parsedScenes(): List<ReelScene> = sceneSteps.map { ReelScene.decode(it) }

    fun wordCount(): Int =
        voiceScript.replace(Regex("\\[.*?\\]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .count { it.isNotBlank() }

    fun spokenScriptClean(): String =
        voiceScript.replace(Regex("\\[[A-Z_\\s]+\\]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun formattedCaptionWithTags(): String {
        val tagLine = hashtags.joinToString(" ") { tag ->
            if (tag.startsWith("#")) tag else "#$tag"
        }
        return buildString {
            append(caption.trim())
            if (callToAction.isNotBlank() && !caption.contains(callToAction.trim(), ignoreCase = true)) {
                append("\n\n")
                append(callToAction.trim())
            }
            if (tagLine.isNotBlank()) {
                append("\n\n")
                append(tagLine)
            }
        }
    }

    fun formatCompleteBrief(): String = buildString {
        appendLine("REEL BRIEF: $title")
        appendLine("Date: $scheduledDate • Post at $bestPostTime • ${durationSeconds}s ($formatType)")
        appendLine("Pillar: $pillar")
        appendLine()
        appendLine("--- 3-SECOND HOOK ---")
        appendLine("On-screen: $onScreenHookText")
        appendLine("Spoken: $hookLine")
        appendLine()
        appendLine("--- SHOT LIST ---")
        parsedScenes().forEachIndexed { idx, scene ->
            appendLine("${idx + 1}. [${scene.timeRange}] ${scene.shotType} — ${scene.direction} (Text: ${scene.onScreenText})")
        }
        appendLine()
        appendLine("--- VOICE SCRIPT ---")
        appendLine(voiceScript)
        appendLine()
        appendLine("--- CAPTION & HASHTAGS ---")
        appendLine(formattedCaptionWithTags())
    }

    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "profileId" to profileId.trim(),
        "scheduledDate" to scheduledDate.trim().take(40),
        "title" to title.trim().take(200),
        "pillar" to pillar.trim().take(100),
        "formatType" to formatType.trim().take(120),
        "durationSeconds" to durationSeconds.coerceIn(5L, 180L),
        "bestPostTime" to bestPostTime.trim().take(80),
        "audioVibe" to audioVibe.trim().take(300),
        "hookLine" to hookLine.trim().take(500),
        "onScreenHookText" to onScreenHookText.trim().take(300),
        "voiceScript" to voiceScript.trim().take(6000),
        "sceneSteps" to sceneSteps.map { it.trim() }.filter { it.isNotEmpty() }.take(12),
        "caption" to caption.trim().take(4000),
        "hashtags" to hashtags.map { it.trim() }.filter { it.isNotEmpty() }.take(30),
        "callToAction" to callToAction.trim().take(400),
        "stage" to resolvedStage().name,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun toContentUpdateMap(): Map<String, Any> = mapOf(
        "scheduledDate" to scheduledDate.trim().take(40),
        "title" to title.trim().take(200),
        "pillar" to pillar.trim().take(100),
        "formatType" to formatType.trim().take(120),
        "durationSeconds" to durationSeconds.coerceIn(5L, 180L),
        "bestPostTime" to bestPostTime.trim().take(80),
        "audioVibe" to audioVibe.trim().take(300),
        "hookLine" to hookLine.trim().take(500),
        "onScreenHookText" to onScreenHookText.trim().take(300),
        "voiceScript" to voiceScript.trim().take(6000),
        "sceneSteps" to sceneSteps.map { it.trim() }.filter { it.isNotEmpty() }.take(12),
        "caption" to caption.trim().take(4000),
        "hashtags" to hashtags.map { it.trim() }.filter { it.isNotEmpty() }.take(30),
        "callToAction" to callToAction.trim().take(400),
        "stage" to resolvedStage().name,
        "updatedAt" to FieldValue.serverTimestamp()
    )
}
