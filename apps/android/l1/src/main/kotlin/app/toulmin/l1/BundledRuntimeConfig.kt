package app.toulmin.l1

/**
 * Locked Android runtime defaults resolved from Phase 0B local device verification
 * (`docs/spikes/RESOLUTION.md`, `S-A1`, `S-A2`, `S-A3`, `S-A5`, `S-N4`).
 */
object BundledRuntimeConfig {
    const val REASONING_WORD_CAP: Int = 40
    const val L1_DEADLINE_MS: Long = 30_000L
    const val L1_SETTLE_CEILING_MS: Long = 120_000L
    const val L1_SLOT_RELEASE: String = "ON_SETTLE"
    const val BM25_MIN_COV: Double = 0.25
    const val PROMPT_VERSION: String = "p2.1"

    // Phase 0B local spike flags:
    // S-A1 false while STABLE remains DOWNLOADABLE offline; PREVIEW works 10/10 on TriageFlatV1.
    // S-A2 false because nested/enum schemas hit -110; flat + text-JSON fallbacks adopted.
    // S-A3 true on PREVIEW (30 calls/schema, reasoning_word_cap=40, l1_deadline_ms=30000).
    const val SPIKE_S_A1_PRIMARY: Boolean = false
    const val SPIKE_S_A2_PRIMARY: Boolean = false
    const val SPIKE_S_A3_PRIMARY: Boolean = true
    const val SPIKE_S_A4_PRIMARY: Boolean = true
    const val SPIKE_S_A5_PRIMARY: Boolean = true
    const val SPIKE_S_N4_PRIMARY: Boolean = true

    const val USE_FLAT_SCHEMA_FALLBACK: Boolean = true
    const val USE_B5_TEXT_JSON_FALLBACK: Boolean = true

    // Frozen Tier A parity hash verified via `pnpm freeze:hash`
    const val EMBEDDED_TIER_A_HASH: String =
        "b5e62a6628776be70b1b6d51326694ee7d345a3362bb894dc3240ea00035afe8"

    fun activeSchemaIdFor(task: String): String = when (task) {
        "TriageV1", "TriageFlatV1" -> if (USE_FLAT_SCHEMA_FALLBACK) "TriageFlatV1" else "TriageV1"
        "VerdictV1", "VerdictFlatV1" -> if (USE_FLAT_SCHEMA_FALLBACK) "VerdictFlatV1" else "VerdictV1"
        "B5CheckV1", "B5CheckV1_text_json" ->
            if (USE_B5_TEXT_JSON_FALLBACK) "B5CheckV1_text_json" else "B5CheckV1"
        "O2PhysicalExtractV1", "O2PhysicalExtractFlatV1" ->
            if (USE_FLAT_SCHEMA_FALLBACK) "O2PhysicalExtractFlatV1" else "O2PhysicalExtractV1"
        else -> task
    }
}
