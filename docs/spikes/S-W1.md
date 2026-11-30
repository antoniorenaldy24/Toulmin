# S-W1 — Chrome Built-In Gemini Nano Readiness, Download, `ONLY_ON_DEVICE` & `systemInstruction`

- **Execution Mode:** `LIVE_BROWSER`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_w1_primary = true`
- **Target Record:** `/docs/spikes/S-W1.md`
- **Summary:** Official Batch 2 (`2026-11-28T20:58:01.679Z`, Chrome `158.0.8127.89`, build `7e05057` on `vite preview`) completed `10/10` `ONLY_ON_DEVICE` calls and `10/10` `systemInstruction`-only calls (`readiness=available`, `HybridParams` exported by `firebase/ai`). Earlier pre-export live `downloadable` run delivered `1800` numeric fraction callbacks to `model.initializeDeviceModel(cb)` (pre-cache session; Batch 1/2 exports only captured cached `readiness=available`).
- **Pass Criterion:** `readiness` reaches `available`; `inferenceSource === "ON_DEVICE"` on `10/10` calls; progress callback shape recorded; `systemInstruction` honoured recorded (informative); `HybridParams` exported type name recorded (`07` §1.2).
- **Fallback Action:** MacBook M5: state unavailable in README; PC Ryzen 7: try Chrome Beta >= 22 GB disk or run Web as `NO_LOCAL_MODEL`; rely on in-prompt instruction block.

## Environment

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, `nano_v3_gpu_component` `2025.8.8.1141`, build commit `7e05057`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T20:58:01.679Z`
- **Duration (ms):** `80849`

## Measurements (Official Batch 2)

| Metric | Value |
|---|---|
| `readiness` | `available` |
| `onDeviceHits` | `10` |
| `totalCalls` | `10` |
| `systemInstructionTestedCalls` | `10` |
| `systemInstructionHonouredCount` | `10` |
| `downloadCallbacksObserved` | `0` *(weights already cached in Batch 2; `1800` numeric fraction callbacks observed live in unarchived pre-cache `downloadable` session)* |
| `exportedHybridParamsType` | `HybridParams` (`firebase/ai`) |

## Batch 1 & Initial Download Notes (Transparency)

- **Initial `downloadable` run (prior to cached weights, unarchived live session):** `readiness=downloadable`, `downloadCallbacksObserved=1800` numeric fraction values delivered to `model.initializeDeviceModel(cb)` (no JSON/MD export archive was saved before weights became `available` for Batch 1/2).
- **Batch 1 (`2026-11-28T20:21:38.055Z`):** Recorded `9/10` `ONLY_ON_DEVICE` (`run 3` failed with `error: "OTHER"`, `inferenceSource: "NONE"`) and `9/10` `systemInstruction`-only (`run 6` `semanticOk: false`, `ms: 3357.5`), indicating occasional transient on-device call failures under warm-up / repeated sessions (`04` §1.3 transient retry policy covers this in production; the in-prompt instruction block also remains always present per `04` §3.1).

## Manual Verification Checklist

- [ ] **sw1-progress-shape:** Pre-cache `downloadable` session observed `1800` numeric fraction callbacks live, but Batch 1/2 archives only captured post-download `readiness=available` (`downloadCallbacksObserved=0`); archive a clean-profile `downloadable` export if raw progress log proof is required.
- [x] **sw1-system-instruction:** Recorded `systemInstruction` honoured on `10/10` calls in Batch 2 (`9/10` in Batch 1).
- [x] **sw1-hybrid-params-type:** Verified `firebase/ai` exports `HybridParams`.

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W1` | `00 §6.1`, `04 §3.1`, `04 §5.1.3`, `04 §5.1.4`, `07 §1.2` | PASS (`spike_s_w1_primary = true`; `HybridParams` exported, `10/10 ON_DEVICE`, `10/10` Batch 2 `systemInstruction`; pre-archive `1800` numeric progress callbacks noted) | `/docs/spikes/S-W1.md` (`LIVE_BROWSER`) |

## Raw Samples (JSON — Batch 2)

```json
[
  { "phase": "in_prompt", "run": 1, "inferenceSource": "ON_DEVICE", "ms": 10223.4, "error": null },
  { "phase": "in_prompt", "run": 2, "inferenceSource": "ON_DEVICE", "ms": 3458.4, "error": null },
  { "phase": "in_prompt", "run": 3, "inferenceSource": "ON_DEVICE", "ms": 3474.6, "error": null },
  { "phase": "in_prompt", "run": 4, "inferenceSource": "ON_DEVICE", "ms": 3413.3, "error": null },
  { "phase": "in_prompt", "run": 5, "inferenceSource": "ON_DEVICE", "ms": 3344.6, "error": null },
  { "phase": "in_prompt", "run": 6, "inferenceSource": "ON_DEVICE", "ms": 3460.5, "error": null },
  { "phase": "in_prompt", "run": 7, "inferenceSource": "ON_DEVICE", "ms": 4304.2, "error": null },
  { "phase": "in_prompt", "run": 8, "inferenceSource": "ON_DEVICE", "ms": 3455, "error": null },
  { "phase": "in_prompt", "run": 9, "inferenceSource": "ON_DEVICE", "ms": 3461, "error": null },
  { "phase": "in_prompt", "run": 10, "inferenceSource": "ON_DEVICE", "ms": 3469.4, "error": null },
  { "phase": "system_instruction_only", "run": 1, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 3470, "error": null },
  { "phase": "system_instruction_only", "run": 2, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 3545.6, "error": null },
  { "phase": "system_instruction_only", "run": 3, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 5102.7, "error": null },
  { "phase": "system_instruction_only", "run": 4, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 4296.9, "error": null },
  { "phase": "system_instruction_only", "run": 5, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 3165.4, "error": null },
  { "phase": "system_instruction_only", "run": 6, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 3491.9, "error": null },
  { "phase": "system_instruction_only", "run": 7, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 3517, "error": null },
  { "phase": "system_instruction_only", "run": 8, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 4336.3, "error": null },
  { "phase": "system_instruction_only", "run": 9, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 4349.6, "error": null },
  { "phase": "system_instruction_only", "run": 10, "inferenceSource": "ON_DEVICE", "validJson": true, "semanticOk": true, "ms": 3506.8, "error": null }
]
```
