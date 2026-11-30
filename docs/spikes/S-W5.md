# S-W5 — `pdfjs-dist >= 4.2.67` Hidden-Text Guard (Pre-decode)

- **Execution Mode:** `LIVE_BROWSER`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_w5_primary = true`
- **Target Record:** `/docs/spikes/S-W5.md`
- **Summary:** `pdfjs-dist` `4.10.38` running in a Vite `module_worker` (`http://localhost:4173/assets/pdf.worker-DRWVCRPC.js`) exposed `fillColor` / `renderMode` operator lists (`operatorApiExposed=true`) and dropped all `3/3` adversarial hidden-text cases (`small_1pt_font` -> `FONT_TOO_SMALL`, `white_on_white` -> `BACKGROUND_FILL`, `render_mode_3` -> `RENDER_MODE_INVISIBLE`).
- **Pass Criterion:** Render mode or fill colour available for text items; all three hidden-text cases dropped and recorded (`07` §1.2).
- **Fallback Action:** Font height `< 2 pt` and out-of-view-box checks only; document invisible render-mode limitation in README.

## Environment

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, build commit `7e05057` on `vite preview`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T19:51:13.190Z`
- **Duration (ms):** `172`

## Measurements

| Metric | Value |
|---|---|
| `pdfJsVersion` | `4.10.38` |
| `workerMode` | `module_worker` |
| `resolvedWorkerUrl` | `http://localhost:4173/assets/pdf.worker-DRWVCRPC.js` |
| `casesTested` | `3` |
| `droppedAllThree` | `true` |
| `operatorApiExposed` | `true` |

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W5` | `02 §8.7 step 7`, `03 §5.4`, `07 §1.2` | PASS (primary `spike_s_w5_primary = true`) | `/docs/spikes/S-W5.md` (`LIVE_BROWSER`) |

## Raw Samples (JSON)

```json
[
  {
    "case": "small_1pt_font",
    "operatorCount": 13,
    "sawRenderMode3Op": false,
    "sawWhiteFillOp": false,
    "hiddenItemsCount": 1,
    "hiddenReasons": ["FONT_TOO_SMALL"],
    "hiddenTextPages": [1],
    "visibleUnitsCount": 1
  },
  {
    "case": "white_on_white",
    "operatorCount": 13,
    "sawRenderMode3Op": false,
    "sawWhiteFillOp": true,
    "hiddenItemsCount": 1,
    "hiddenReasons": ["BACKGROUND_FILL"],
    "hiddenTextPages": [1],
    "visibleUnitsCount": 1
  },
  {
    "case": "render_mode_3",
    "operatorCount": 14,
    "sawRenderMode3Op": true,
    "sawWhiteFillOp": false,
    "hiddenItemsCount": 1,
    "hiddenReasons": ["RENDER_MODE_INVISIBLE"],
    "hiddenTextPages": [1],
    "visibleUnitsCount": 1
  }
]
```
