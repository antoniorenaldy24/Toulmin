# S-W2 — Web `VerdictV1` Key Order Under `responseConstraint`

- **Execution Mode:** `LIVE_BROWSER`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_w2_primary = true`
- **Target Record:** `/docs/spikes/S-W2.md`
- **Summary:** `S-W2` observed `50/50` `VerdictV1` outputs in canonical `s01 -> s02 -> s03 -> s04` order under `responseConstraint` (confirmed in both Batch 1 `20:23:45.960Z` and Batch 2 `20:59:31.734Z`).
- **Pass Criterion:** `50/50` `VerdictV1` outputs in the order `s01 -> s02 -> s03 -> s04` (`07` §1.2).
- **Fallback Action:** Prefixed keys stay; L0 key-order check forces `NEI_SILENT_ESCALATE`.

## Environment

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, `nano_v3_gpu_component` `2025.8.8.1141`, build commit `7e05057`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T20:59:31.734Z`
- **Duration (ms):** `209137`

## Measurements (Official Batch 2)

| Metric | Value |
|---|---|
| `orderedCount` | `50` |
| `totalCalls` | `50` |
| `violationCount` | `0` |

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W2` | `04 §2.1`, `07 §1.2` | PASS (`50/50` canonical key order; `spike_s_w2_primary = true`) | `/docs/spikes/S-W2.md` (`LIVE_BROWSER`) |
