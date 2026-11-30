# S-W4 — Web L1 Latency Split, Deadline, Session Reuse & Abort

- **Execution Mode:** `LIVE_BROWSER`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_w4_primary = true`
- **Target Record:** `/docs/spikes/S-W4.md`
- **Summary:** Official full Batch 1 (`2026-11-28T20:36:36.509Z`, `30` sequential calls/schema across `TriageV1`, `VerdictV1`, `VerdictV1_cap30`, `B5CheckV1`): `VerdictV1` (cap 40) `p95 = 4465.9 ms` (`<= 6000 ms` pass threshold), `t_session_est = 200.7 ms` (`<= 1000 ms`), `l1_deadline_ms = 20000` (`max(20000, 2 * 4498.2)`), `abortSupported = true` (`ABORTED_IN_STREAM`). Thus `reasoning_word_cap = 40` stays the calibrated Web variant (`spike_s_w4_primary = true`).
- **Pass Criterion:** Stage 2 (cap 40) `p95 <= 6 s`; `t_session <= 1 s` recorded (informative); per-call abort recorded; `l1_deadline_ms = max(20000, 2 * p99)` per schema (`07` §1.2).
- **Fallback Action:** `reasoning_word_cap = 30` (`VerdictV1_cap30`) before `l0-freeze-a` if `p95 > 6 s`; discard-on-arrival only if abort unavailable.

## Environment

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, `nano_v3_gpu_component` `2025.8.8.1141`, build commit `7e05057`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T20:36:36.509Z`
- **Duration (ms):** `445836`

## Measurements (Official Batch 1 — 30 Calls / Schema)

| Metric | Value |
|---|---|
| `callsPerSchema` | `30` |
| `TriageV1_p50_ms` | `3497.4` |
| `TriageV1_p95_ms` | `4337.7` |
| `TriageV1_p99_ms` | `4371.1` |
| `TriageV1_deadline_ms` | `20000` |
| `TriageV1_t_session_est_ms` | `273.7` |
| `TriageV1_t_prefill_median_ms` | `1714.2` |
| `TriageV1_t_decode_median_ms` | `1783.5` |
| `VerdictV1_p50_ms` | `4206.6` |
| `VerdictV1_p95_ms` | `4465.9` |
| `VerdictV1_p99_ms` | `4498.2` |
| `VerdictV1_deadline_ms` | `20000` |
| `VerdictV1_t_session_est_ms` | `200.7` |
| `VerdictV1_t_prefill_median_ms` | `1142.55` |
| `VerdictV1_t_decode_median_ms` | `3077.1` |
| `VerdictV1_cap30_p50_ms` | `4049.5` |
| `VerdictV1_cap30_p95_ms` | `4318.3` |
| `VerdictV1_cap30_p99_ms` | `4331` |
| `VerdictV1_cap30_deadline_ms` | `20000` |
| `VerdictV1_cap30_t_session_est_ms` | `119.7` |
| `VerdictV1_cap30_t_prefill_median_ms` | `1141.15` |
| `VerdictV1_cap30_t_decode_median_ms` | `2913.95` |
| `B5CheckV1_p50_ms` | `2535.6` |
| `B5CheckV1_p95_ms` | `2737.6` |
| `B5CheckV1_p99_ms` | `2750.1` |
| `B5CheckV1_deadline_ms` | `20000` |
| `B5CheckV1_t_session_est_ms` | `126.9` |
| `B5CheckV1_t_prefill_median_ms` | `821.4` |
| `B5CheckV1_t_decode_median_ms` | `1715.25` |
| `tPrefillMedianMs` | `1141.65` |
| `tDecodeMedianMs` | `2620.15` |
| `tDecodeDiffEstMs` | `288.7` |
| `abortSupported` | `true` |
| `abortOutcome` | `ABORTED_IN_STREAM` |

## Phase 2 Session-Recycling / Resilience Observation (Batch 2)

In the subsequent Batch 2 suite run (`2026-11-28T21:25:40.085Z`, after `>213` accumulated on-device calls in the same browser tab over ~86 minutes across Batch 1 + `S-W10` + Batch 2 `S-W1..S-W3`), `S-W4` encountered `An unknown error occurred: kErrorUnknown` inside Chrome's built-in Prompt API runtime. This does not alter the Phase 0 `S-W4` latency/cap measurement from Batch 1, and is recorded as a **Phase 2 Web L1 runtime requirement**: implement clean session recycling / model-instance recovery and transient `OTHER` retry handling (`04` §1.3) for long-lived tabs.

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W4` | `04 §1.3`, `04 §1.4`, `04 §1.5`, `04 §2.3`, `04 §5.1.7`, `00 D-21`, `07 §1.2` | PASS (`VerdictV1 p95=4465.9 ms <= 6000 ms`, `reasoning_word_cap=40`, `l1_deadline_ms=20000`, `abortOutcome=ABORTED_IN_STREAM`; `spike_s_w4_primary = true`) | `/docs/spikes/S-W4.md` (`LIVE_BROWSER`) |

## Raw Samples (JSON — Batch 1)

```json
[
  { "schemaId": "TriageV1", "p50Ms": 3497.4, "p95Ms": 4337.7, "p99Ms": 4371.1, "recommendedDeadlineMs": 20000, "tSessionEstMs": 273.7, "tPrefillMedianMs": 1714.2, "tDecodeMedianMs": 1783.5, "medianOutputTokens": 30 },
  { "schemaId": "VerdictV1", "p50Ms": 4206.6, "p95Ms": 4465.9, "p99Ms": 4498.2, "recommendedDeadlineMs": 20000, "tSessionEstMs": 200.7, "tPrefillMedianMs": 1142.55, "tDecodeMedianMs": 3077.1, "medianOutputTokens": 77.5 },
  { "schemaId": "VerdictV1_cap30", "p50Ms": 4049.5, "p95Ms": 4318.3, "p99Ms": 4331, "recommendedDeadlineMs": 20000, "tSessionEstMs": 119.7, "tPrefillMedianMs": 1141.15, "tDecodeMedianMs": 2913.95, "medianOutputTokens": 74.5 },
  { "schemaId": "B5CheckV1", "p50Ms": 2535.6, "p95Ms": 2737.6, "p99Ms": 2750.1, "recommendedDeadlineMs": 20000, "tSessionEstMs": 126.9, "tPrefillMedianMs": 821.4, "tDecodeMedianMs": 1715.25, "medianOutputTokens": 55.5 }
]
```
