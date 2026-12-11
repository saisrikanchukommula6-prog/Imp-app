package com.example

import com.example.data.CreatorProfile
import com.example.data.ReelPack
import com.example.data.ReelScene
import com.example.data.ReelStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelModelTest {

    @Test
    fun reelScene_roundTripsCleanly() {
        val scene = ReelScene(
            timeRange = "0:00-0:03",
            shotType = "Close-Up",
            onScreenText = "Stop Guessing Hooks",
            direction = "Look directly into lens and snap fingers"
        )
        val encoded = scene.encode()
        val decoded = ReelScene.decode(encoded)
        assertEquals("0:00-0:03", decoded.timeRange)
        assertEquals("Close-Up", decoded.shotType)
        assertEquals("Stop Guessing Hooks", decoded.onScreenText)
        assertEquals("Look directly into lens and snap fingers", decoded.direction)
    }

    @Test
    fun reelPack_spokenScriptCleanStripsCuesAndFormatsCaption() {
        val reel = ReelPack(
            id = "reel_abc",
            userId = "user_1",
            profileId = "prof_1",
            scheduledDate = "2026-12-11",
            title = "Hook Formula",
            pillar = "Growth",
            formatType = "Talking Head",
            durationSeconds = 25L,
            hookLine = "Never open a Reel with hey guys.",
            voiceScript = "Never open a Reel with hey guys. [PAUSE] Start mid-action instead.",
            caption = "Save this hook checklist for tonight.",
            hashtags = listOf("reelsgrowth", "#contentcreator"),
            callToAction = "Comment HOOK for the template.",
            stage = "UNKNOWN_FUTURE_STAGE"
        )

        assertEquals(ReelStage.DRAFT, reel.resolvedStage())
        assertEquals(
            "Never open a Reel with hey guys. Start mid-action instead.",
            reel.spokenScriptClean()
        )
        assertEquals(10, reel.wordCount())

        val formatted = reel.formattedCaptionWithTags()
        assertTrue(formatted.contains("Save this hook checklist for tonight."))
        assertTrue(formatted.contains("Comment HOOK for the template."))
        assertTrue(formatted.contains("#reelsgrowth #contentcreator"))

        val map = reel.toCreateMap("user_1")
        assertFalse(map.containsKey("id"))
        assertEquals("DRAFT", map["stage"])
    }

    @Test
    fun creatorProfile_toCreateMapExcludesDocumentId() {
        val profile = CreatorProfile(
            id = "prof_1",
            userId = "user_1",
            instagramHandle = "@reelforge",
            niche = "Tech Creators"
        )
        val map = profile.toCreateMap("user_1")
        assertFalse(map.containsKey("id"))
        assertEquals("@reelforge", map["instagramHandle"])
    }
}
