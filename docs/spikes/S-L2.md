# S-L2 — L2 Single-Call Grounded Adjudication (`ONLY_IN_CLOUD` + `googleSearch` + `responseSchema`)

- **Execution Mode:** `PENDING_BLAZE`
- **Outcome:** **PENDING_BLAZE**
- **Feature Flag:** `spike_s_l2_primary = false` *(remains at conservative fallback until Blaze execution)*
- **Target Record:** `/docs/spikes/S-L2.md`
- **Pass Criterion:** `>= 9/10` valid `L2Verdict` JSON and `>= 9/10` non-empty `searchEntryPoint` + `groundingChunks`; no `finishReason = MAX_TOKENS` at `2048`; `thinkingLevel: "LOW"` acceptance and per-call cost of `l2Adjudicate` + `l2AdjudicateProvided` recorded (`07` §1.3).
- **Fallback Action:** Single-call text-JSON fallback (`L2_MODE = "TEXT_JSON"`); omit `thinkingConfig` if rejected; raise `maxOutputTokens` to `4096` if `MAX_TOKENS`; lower pool sizes in `/global/state.pools` if cost exceeds assumed range (`04` §3.6, `05` §6).
- **Marker Locations:** `04 §3.6.1`, `04 §3.6.4`, `07 §1.3`

## Status & Blocking Dependency

Not executed in Phase 0B local batch because `ONLY_IN_CLOUD` calls on `gemini-3.8-flash` via Firebase AI Logic require Google Cloud Blaze billing activation (currently pending support ticket review).
