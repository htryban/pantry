package com.trydent.pantry.core.ai

/** Filters a provider's raw model list down to useful chat models and orders it (stable, newest, small/cheap tier first). */
object ModelRanking {
    private val GEMINI_EXCLUDE = listOf(
        "agent", "antigravity", "deep-research", "research", "computer-use", "tts", "image", "imagen", "veo",
        "embedding", "embed", "aqa", "live", "audio", "native-audio", "robotics", "learnlm", "gemma",
        "banana", "genie", "lyria", "omni", "transcribe", "customtools",
    )
    private val OPENAI_EXCLUDE = listOf("audio", "realtime", "transcribe", "tts", "image", "search", "embedding", "moderation", "instruct", "codex")
    private val OPENAI_ID = Regex("^(gpt-|o\\d)")
    private val OPENAI_SNAPSHOT = Regex("-\\d{4}-\\d{2}-\\d{2}$")
    private val UNSTABLE = listOf("preview", "experimental", "-exp", "beta", "alpha")
    private val DATES = Regex("\\d{4}-\\d{2}-\\d{2}|\\d{8}|\\d{2}-\\d{4}")
    private val VERSION = Regex("(\\d+)(?:[.-](\\d{1,2})(?!\\d))?")

    fun rank(provider: AiProvider, models: List<AiModel>): List<AiModel> = when (provider) {
        AiProvider.CUSTOM -> models
        AiProvider.GEMINI -> sortAndMark(preferLite = true, models = dedupeLatest(dedupeByLabel(models.filter { m ->
            val t = (m.id + " " + m.label).lowercase()
            GEMINI_EXCLUDE.none { it in t }
        })))
        AiProvider.OPENAI -> {
            val kept = models.filter { m ->
                val id = m.id.lowercase()
                OPENAI_ID.containsMatchIn(id) && OPENAI_EXCLUDE.none { it in id }
            }
            val ids = kept.map { it.id }.toSet()
            sortAndMark(kept.filterNot { OPENAI_SNAPSHOT.containsMatchIn(it.id) && it.id.replace(OPENAI_SNAPSHOT, "") in ids })
        }
        AiProvider.CLAUDE -> sortAndMark(models)
    }

    /** Dedupe by display name, keeping the shorter (then alphabetically first) id. */
    private fun dedupeByLabel(models: List<AiModel>): List<AiModel> =
        models.groupBy { it.label.trim().lowercase() }
            .values.map { g -> g.minWith(compareBy<AiModel>({ it.id.length }, { it.id })) }

    private fun family(id: String): String =
        id.removeSuffix("-latest").replace(DATES, "").replace(Regex("\\d+(\\.\\d+)*"), "")
            .replace(Regex("-+"), "-").trim('-')

    /** Drop "-latest" aliases when a pinned model of the same family exists. */
    private fun dedupeLatest(models: List<AiModel>): List<AiModel> {
        val pinned = models.filterNot { it.id.endsWith("-latest") }.map { family(it.id) }.toSet()
        return models.filterNot { it.id.endsWith("-latest") && family(it.id) in pinned }
    }

    private fun isStable(m: AiModel): Boolean {
        val t = (m.id + " " + m.label).lowercase()
        return UNSTABLE.none { it in t }
    }

    /** (major, minor) parsed from the id, e.g. gemini-3.5-flash -> 3.5, claude-haiku-5-5 -> 5.5. */
    fun version(id: String): Pair<Int, Int> {
        val m = VERSION.find(id.lowercase().replace(DATES, "")) ?: return 0 to 0
        return (m.groupValues[1].toIntOrNull() ?: 0) to (m.groupValues[2].toIntOrNull() ?: 0)
    }

    /** 0 = lite/nano, 1 = flash/mini/haiku (small and fast), 2 = standard, 3 = largest. */
    fun tier(id: String): Int {
        // Whole words only: "gemini" contains "mini".
        val t = id.lowercase().split(Regex("[^a-z]+")).toSet()
        return when {
            "lite" in t || "nano" in t -> 0
            "flash" in t || "mini" in t || "haiku" in t -> 1
            "opus" in t || "ultra" in t -> 3
            else -> 2
        }
    }

    private fun sortAndMark(models: List<AiModel>, preferLite: Boolean = false): List<AiModel> {
        val sorted = models.sortedWith(
            compareBy<AiModel> { if (isStable(it)) 0 else 1 }
                .thenByDescending { version(it.id).first }
                .thenByDescending { version(it.id).second }
                .thenBy { tier(it.id) }
                .thenBy { it.id },
        )
        // Recommend the newest small/fast model and list it first. On Gemini that is Flash-Lite: newer, larger
        // models can be paid-only, and an unknown tier name must never win just for being newest.
        val small = if (preferLite) listOf(0, 1) else listOf(1, 0)
        val top = small.firstNotNullOfOrNull { t -> sorted.firstOrNull { tier(it.id) == t } } ?: sorted.firstOrNull() ?: return sorted
        return listOf(top.copy(recommended = true)) + sorted.filter { it.id != top.id }
    }

    /**
     * The model to select. Keeps [saved] when it is listed, or when it is a custom id the user typed (anything
     * other than the untouched [fallback]). Blank, or a [fallback] the key can't see, becomes the recommended model.
     */
    fun choose(saved: String, fallback: String, ranked: List<AiModel>): String {
        if (ranked.isEmpty()) return saved
        if (saved.isNotBlank() && (ranked.any { it.id == saved } || saved != fallback)) return saved
        return ranked.firstOrNull { it.recommended }?.id ?: ranked.first().id
    }
}
