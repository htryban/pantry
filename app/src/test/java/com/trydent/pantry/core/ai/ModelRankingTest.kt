package com.trydent.pantry.core.ai

import org.junit.Assert.*
import org.junit.Test

class ModelRankingTest {
    private fun m(id: String, label: String = id) = AiModel(id, label)

    private val gemini = listOf(
        m("antigravity-agent-preview", "Antigravity Agent Preview"),
        m("antigravity-agent-preview-02", "Antigravity Agent Preview"),
        m("antigravity-agent-preview-latest", "Antigravity Agent Preview Latest"),
        m("deep-research-max-preview-04-2026", "Deep Research Max Preview (Apr-21-2026)"),
        m("deep-research-preview", "Deep Research Preview"),
        m("gemini-2.5-computer-use-preview-10-2025", "Gemini 2.5 Computer Use Preview 10-2025"),
        m("gemini-2.5-flash", "Gemini 2.5 Flash"),
        m("gemini-2.5-flash-002", "Gemini 2.5 Flash"),
        m("gemini-2.5-pro", "Gemini 2.5 Pro"),
        m("gemini-3.5-flash", "Gemini 3.5 Flash"),
        m("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite"),
        m("gemini-3.5-pro-preview", "Gemini 3.5 Pro Preview"),
        m("gemini-flash-latest", "Gemini Flash Latest"),
        m("gemini-embedding-001", "Gemini Embedding 001"),
        m("imagen-4", "Imagen 4"),
        m("veo-3", "Veo 3"),
        m("gemini-2.5-flash-preview-tts", "Gemini 2.5 Flash Preview TTS"),
        m("gemini-2.5-flash-native-audio", "Gemini 2.5 Flash Native Audio"),
        m("gemma-3-27b-it", "Gemma 3 27B"),
    )

    @Test fun geminiFiltersAndSorts() {
        val r = ModelRanking.rank(AiProvider.GEMINI, gemini)
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-2.5-flash", "gemini-2.5-pro", "gemini-3.5-pro-preview"),
            r.map { it.id },
        )
    }

    @Test fun geminiRecommendsLiteAndKeepsLabelsDeduped() {
        val r = ModelRanking.rank(AiProvider.GEMINI, gemini)
        assertEquals(listOf("gemini-3.5-flash-lite"), r.filter { it.recommended }.map { it.id })
        assertEquals(1, r.count { it.label == "Gemini 2.5 Flash" })
        assertFalse(r.any { it.id.endsWith("-latest") })
    }

    /** Ids from a real key's list, December 2026. */
    @Test fun geminiRealListNeverRecommendsUnknownTier() {
        val r = ModelRanking.rank(AiProvider.GEMINI, listOf(
            "gemini-4-argon", "gemini-4-carbon", "gemini-4-helium", "gemini-4-hydrogen", "gemini-4-neon", "genie-4", "lyria-4",
            "gemini-3.8-flash", "gemini-3.7-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-3.5-flash",
            "gemini-3.5-transcribe", "lyria-3.5", "gemini-3.1-flash-lite", "gemini-nano-banana-3", "gemini-2.5-flash-lite",
            "gemini-2.5-flash", "gemini-2.5-pro", "gemini-omni-1.2-flash", "gemini-transcribe-1", "gemini-helium",
            "gemini-3.1-flash-lite-preview", "gemini-3.1-pro-preview", "gemini-3.1-pro-preview-customtools", "lyria-3-clip-preview",
        ).map { m(it) })
        assertEquals("gemini-3.5-flash-lite", r.single { it.recommended }.id)
        assertEquals("gemini-3.5-flash-lite", r.first().id)
        assertTrue(r.none { x -> listOf("genie", "lyria", "banana", "omni", "transcribe", "customtools").any { it in x.id } })
        assertTrue(r.any { it.id == "gemini-4-argon" })
        assertEquals(2, ModelRanking.tier("gemini-4-argon"))
    }

    @Test fun latestKeptWhenNoPinnedFamily() {
        val r = ModelRanking.rank(AiProvider.GEMINI, listOf(m("gemini-pro-latest", "Gemini Pro Latest"), m("gemini-2.5-flash", "Gemini 2.5 Flash")))
        assertTrue(r.any { it.id == "gemini-pro-latest" })
    }

    @Test fun openAi() {
        val r = ModelRanking.rank(AiProvider.OPENAI, listOf(
            "gpt-5", "gpt-5-mini", "gpt-5-mini-2025-08-07", "gpt-4o", "gpt-4o-audio-preview", "gpt-realtime", "o3", "o4-mini",
            "text-embedding-3-small", "omni-moderation-latest", "gpt-image-1", "gpt-4o-transcribe", "gpt-4o-search-preview",
            "gpt-3.5-turbo-instruct", "gpt-5-codex", "whisper-1", "dall-e-3", "tts-1",
        ).map { m(it) })
        assertEquals(listOf("gpt-5-mini", "gpt-5", "o4-mini", "gpt-4o", "o3"), r.map { it.id })
        assertEquals("gpt-5-mini", r.single { it.recommended }.id)
    }

    @Test fun claudeKeepsAllNewestSmallFirst() {
        val r = ModelRanking.rank(AiProvider.CLAUDE, listOf(
            m("claude-sonnet-4-20250514"), m("claude-haiku-5-5"), m("claude-opus-5-5"), m("claude-3-5-haiku-20241022"), m("claude-sonnet-5-5"),
        ))
        assertEquals(5, r.size)
        assertEquals(listOf("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5"), r.take(3).map { it.id })
        assertEquals("claude-haiku-5-5", r.single { it.recommended }.id)
    }

    @Test fun customUntouched() {
        val l = listOf(m("zeta"), m("alpha"))
        assertEquals(l, ModelRanking.rank(AiProvider.CUSTOM, l))
    }

    @Test fun versions() {
        assertEquals(3 to 5, ModelRanking.version("gemini-3.5-flash"))
        assertEquals(5 to 5, ModelRanking.version("claude-haiku-5-5"))
        assertEquals(4 to 0, ModelRanking.version("claude-sonnet-4-20250514"))
        assertEquals(4 to 1, ModelRanking.version("gpt-4.1-mini"))
    }

    @Test fun choose() {
        val r = ModelRanking.rank(AiProvider.GEMINI, gemini)
        assertEquals("gemini-3.5-flash-lite", ModelRanking.choose("", "gemini-2.5-flash-x", r))
        assertEquals("gemini-2.5-pro", ModelRanking.choose("gemini-2.5-pro", "gemini-3.5-flash-lite", r))
        assertEquals("gemini-3.5-flash-lite", ModelRanking.choose("gemini-old-default", "gemini-old-default", r))
        assertEquals("my-tuned", ModelRanking.choose("my-tuned", "gemini-3.5-flash-lite", r))
    }
}
