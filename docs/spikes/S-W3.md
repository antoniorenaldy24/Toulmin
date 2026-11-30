# S-W3 — Prompt API `inputQuota` / `contextWindow`, `omitResponseConstraintInput` & Stage 1 Token Ceiling (Pre-decode)

- **Execution Mode:** `LIVE_BROWSER`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_w3_primary = true`
- **Target Record:** `/docs/spikes/S-W3.md`
- **Summary:** Official Batch 2 (`2026-11-28T21:03:08.265Z`) read `contextWindow=9216` via Chrome 158 Prompt API (`measureContextUsage`), measured `90` prompts across `3` schemas (`TriageV1`, `VerdictV1`, `B5CheckV1`) including `10` Stage 1 prompts with 80-word sentences (`stage1Prompt80TokensBare=1641`, `stage1RecommendedCeiling=1806`), and confirmed `omitOptionForwarded=true` with a `13.22%` median prefill latency reduction (`2960.05 ms` -> `2568.85 ms`, `20` calls/way).
- **Pass Criterion:** `inputQuota` / `contextWindow` readable; 80-word Stage 1 ceiling set to max + 10%; prefill time drops >= 10% or usage measurement confirms schema exclusion (`07` §1.2).
- **Fallback Action:** Assume `9,216` tokens; truncate sentences above 80 words; do not pass `omitResponseConstraintInput`.

## Environment

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, `nano_v3_gpu_component` `2025.8.8.1141`, build commit `7e05057`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T21:03:08.265Z`
- **Duration (ms):** `187498`

## Measurements (Official Batch 2)

| Metric | Value |
|---|---|
| `inputQuota` | `9216` |
| `contextWindow` | `9216` |
| `legacyInputQuota` | `null` |
| `quotaApiSurface` | `contextWindow` |
| `usageApiSurface` | `measureContextUsage` |
| `sessionApiMembers` | `contextUsage,contextWindow,oncontextoverflow,append,clone,destroy,measureContextUsage,prompt,promptStreaming,constructor` |
| `measureOptionsError` | `null` |
| `promptsMeasuredTotal` | `90` |
| `stage1Prompt80TokensBare` | `1641` |
| `stage1Prompt80TokensWithSchema` | `1641` |
| `stage1Prompt80TokensOmittedSchema` | `1641` |
| `stage2PromptTokensMedian` | `455` |
| `b5PromptTokensMedian` | `232` |
| `stage1RecommendedCeiling` | `1806` |
| `prefillCallsPerWay` | `20` |
| `prefillMedianWithSchemaMs` | `2960.05` |
| `prefillMedianOmittedMs` | `2568.85` |
| `prefillDropPct` | `13.22` |
| `omitOptionForwarded` | `true` |

## API Surface Note (Chrome 158)

Chrome 158 exposes `session.contextWindow` (`9216`) and `session.measureContextUsage(...)` in place of legacy `inputQuota` / `measureInputUsage`. Because `measureContextUsage` measures prompt text identically (`1641` tokens) whether `responseConstraint` is omitted or passed, forwarding verification used the 20-call-per-way prefill benchmark, proving a `13.22%` drop (`>= 10%` pass threshold; Batch 1 independently measured `13.62%` drop).

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W3` | `04 §1.4`, `04 §2.2`, `07 §1.2` | PASS (`contextWindow=9216`, `stage1RecommendedCeiling=1806`, `omitOptionForwarded=true` `-13.22%` prefill; `spike_s_w3_primary = true`) | `/docs/spikes/S-W3.md` (`LIVE_BROWSER`) |

## Raw Samples (JSON — Batch 2)

```json
[
  { "schemaId": "TriageV1", "sampleIndex": 0, "quotaApiSurface": "contextWindow", "usageApiSurface": "measureContextUsage", "tokensBarePrompt": 1640, "tokensWithSchema": 1640, "tokensOmitResponseConstraintInput": 1640 },
  { "schemaId": "TriageV1", "sampleIndex": 1, "quotaApiSurface": "contextWindow", "usageApiSurface": "measureContextUsage", "tokensBarePrompt": 1640, "tokensWithSchema": 1640, "tokensOmitResponseConstraintInput": 1640 },
  { "schemaId": "VerdictV1", "sampleIndex": 0, "quotaApiSurface": "contextWindow", "usageApiSurface": "measureContextUsage", "tokensBarePrompt": 453, "tokensWithSchema": 453, "tokensOmitResponseConstraintInput": 453 },
  { "schemaId": "VerdictV1", "sampleIndex": 1, "quotaApiSurface": "contextWindow", "usageApiSurface": "measureContextUsage", "tokensBarePrompt": 453, "tokensWithSchema": 453, "tokensOmitResponseConstraintInput": 453 },
  { "schemaId": "B5CheckV1", "sampleIndex": 0, "quotaApiSurface": "contextWindow", "usageApiSurface": "measureContextUsage", "tokensBarePrompt": 232, "tokensWithSchema": 232, "tokensOmitResponseConstraintInput": 232 },
  { "schemaId": "B5CheckV1", "sampleIndex": 1, "quotaApiSurface": "contextWindow", "usageApiSurface": "measureContextUsage", "tokensBarePrompt": 232, "tokensWithSchema": 232, "tokensOmitResponseConstraintInput": 232 }
]
```
