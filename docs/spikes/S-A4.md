# S-A4 — Android Bundled ML Kit OCR, Capture Gate, Select-Row & PdfRenderer (Pre-decode)

- **Execution Mode:** `LIVE_ANDROID_DEVICE`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_a4_primary = true`
- **Target Record:** `/docs/spikes/S-A4.md`
- **Summary:** Select-row accuracy=`1.0` (`10/10`), `tiltedRejected=6/6`, `cleanRejected=0/10`, `shortAccepted=4/4`, `shortIqrSkipped=4/4`, `anglePopulated=20/20`, `cornerPointsPopulated=20/20`, `pdfTextApi=true`, `pdfExtractedNonEmpty=true`.
- **Pass Criterion:** OCR offline; Select-row accuracy `>= 0.90` on 10 tables (`>= 3` two-row headers); 3-deg IQR rejects `>= 5/6` tilted & `<= 1/10` clean; `4/4` short tables skip IQR and pass; `angle` or `cornerPoints` populated; `PdfRenderer` text recorded (`07` §1.4).
- **Fallback Action:** Raise IQR threshold in 0.5-deg steps up to 4.5 deg if clean rejected > 1; deskew from `cornerPoints` if `angle` missing; render PDF pages to `Bitmap` + ML Kit OCR if `PdfRenderer` text API absent.
- **Duration (ms):** `1316`

## Environment

- **Device / SoC:** `Xiaomi 2506BPN68G` (SoC: `MT6991`)
- **Android OS:** Android `16` (SDK `36`), `Airplane Mode=true`
- **AICore / Model:** `installed=true`, `versionName=26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`, `versionCode=545582`, `baseModelName=n/a`
- **Firebase Config:** `hasGoogleServicesJson=true`, `firebaseAppInitialized=true`
- **Pinned SDKs:** `firebaseBom=35.2.0`, `firebaseAi=18.2.0`, `firebaseAiOndevice=16.0.0-beta08`, `firebaseAiKsp=17.0.0`, `mlkitTextRecognition=16.0.1`, `room=2.8.5`
- **Recorded At:** `2026-11-28T14:55:33.277Z`

## Measurements

| Metric | Value |
|---|---|
| `selectRowAccuracy` | `1.0` |
| `cleanCorrect` | `10` |
| `cleanAccepted` | `10` |
| `cleanRejected` | `0` |
| `tiltedRejected` | `6` |
| `shortAccepted` | `4` |
| `shortIqrSkipped` | `4` |
| `anglePopulatedCount` | `20` |
| `cornerPointsPopulatedCount` | `20` |
| `pdfTextApiFound` | `true` |
| `pdfExtractedNonEmpty` | `true` |

## Manual Verification Checklist

- [ ] **sa4-real-photos:** Run `MS-O2` 30 printed photos + 6 capture-gate + 4 short-table photos on physical Xiaomi 15T Pro camera before Phase 1 `O2` evaluation (`07` §4.10).

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-A4` | `06 §3.1`, `06 §3.8`, `07 §1.4` | PASS (primary `spike_s_a4_primary = true`) | `/docs/spikes/S-A4.md` (`LIVE_ANDROID_DEVICE`) |

## Raw Samples (JSON)

```json
[
  { "caseId": "o2-table-0", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Baseline · Group: DrugA; Baseline · Count: 40; Followup · Outcome: -10%", "expected": "Baseline · Group: DrugA; Baseline · Count: 40; Followup · Outcome: -10%" },
  { "caseId": "o2-table-1", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Baseline · Group: DrugA; Baseline · Count: 41; Followup · Outcome: -11%", "expected": "Baseline · Group: DrugA; Baseline · Count: 41; Followup · Outcome: -11%" },
  { "caseId": "o2-table-2", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Baseline · Group: DrugA; Baseline · Count: 42; Followup · Outcome: -12%", "expected": "Baseline · Group: DrugA; Baseline · Count: 42; Followup · Outcome: -12%" },
  { "caseId": "o2-table-3", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Baseline · Group: DrugA; Baseline · Count: 43; Followup · Outcome: -13%", "expected": "Baseline · Group: DrugA; Baseline · Count: 43; Followup · Outcome: -13%" },
  { "caseId": "o2-table-4", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Arm: Active; N: 54; Delta: 16%", "expected": "Arm: Active; N: 54; Delta: 16%" },
  { "caseId": "o2-table-5", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Arm: Active; N: 55; Delta: 17%", "expected": "Arm: Active; N: 55; Delta: 17%" },
  { "caseId": "o2-table-6", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Arm: Active; N: 56; Delta: 18%", "expected": "Arm: Active; N: 56; Delta: 18%" },
  { "caseId": "o2-table-7", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Arm: Active; N: 57; Delta: 19%", "expected": "Arm: Active; N: 57; Delta: 19%" },
  { "caseId": "o2-table-8", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Arm: Active; N: 58; Delta: 20%", "expected": "Arm: Active; N: 58; Delta: 20%" },
  { "caseId": "o2-table-9", "category": "CLEAN_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 0, "iqrDeg": -1.0, "medianAngleDeg": 0.0, "evidenceString": "Arm: Active; N: 59; Delta: 21%", "expected": "Arm: Active; N: 59; Delta: 21%" },
  { "caseId": "o2-gate-tilt-0", "category": "CAPTURE_GATE_TILTED", "accepted": false, "iqrSkipped": false, "qualifyingLines": 5, "iqrDeg": 6.508279502391815, "medianAngleDeg": 0.8793145418167114, "evidenceString": "", "expected": "" },
  { "caseId": "o2-gate-tilt-1", "category": "CAPTURE_GATE_TILTED", "accepted": false, "iqrSkipped": false, "qualifyingLines": 5, "iqrDeg": 6.508279502391815, "medianAngleDeg": 0.8793145418167114, "evidenceString": "", "expected": "" },
  { "caseId": "o2-gate-tilt-2", "category": "CAPTURE_GATE_TILTED", "accepted": false, "iqrSkipped": false, "qualifyingLines": 5, "iqrDeg": 6.508279502391815, "medianAngleDeg": 0.8793145418167114, "evidenceString": "", "expected": "" },
  { "caseId": "o2-gate-tilt-3", "category": "CAPTURE_GATE_TILTED", "accepted": false, "iqrSkipped": false, "qualifyingLines": 5, "iqrDeg": 6.508279502391815, "medianAngleDeg": 0.8793145418167114, "evidenceString": "", "expected": "" },
  { "caseId": "o2-gate-tilt-4", "category": "CAPTURE_GATE_TILTED", "accepted": false, "iqrSkipped": false, "qualifyingLines": 5, "iqrDeg": 6.508279502391815, "medianAngleDeg": 0.8793145418167114, "evidenceString": "", "expected": "" },
  { "caseId": "o2-gate-tilt-5", "category": "CAPTURE_GATE_TILTED", "accepted": false, "iqrSkipped": false, "qualifyingLines": 5, "iqrDeg": 6.508279502391815, "medianAngleDeg": 0.8793145418167114, "evidenceString": "", "expected": "" },
  { "caseId": "o2-short-table-0", "category": "SHORT_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 3, "iqrDeg": -1.0, "medianAngleDeg": 5.05816650390625, "evidenceString": "Arm alpha N delta: Cohort beta 20 18%", "expected": "Arm: Cohort; N: 20; Delta: 18%" },
  { "caseId": "o2-short-table-1", "category": "SHORT_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 3, "iqrDeg": -1.0, "medianAngleDeg": 5.05816650390625, "evidenceString": "Arm alpha N delta: Cohort beta 20 18%", "expected": "Arm: Cohort; N: 21; Delta: 18%" },
  { "caseId": "o2-short-table-2", "category": "SHORT_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 3, "iqrDeg": -1.0, "medianAngleDeg": 5.05816650390625, "evidenceString": "Arm alpha N delta: Cohort beta 20 18%", "expected": "Arm: Cohort; N: 22; Delta: 18%" },
  { "caseId": "o2-short-table-3", "category": "SHORT_TABLE", "accepted": true, "iqrSkipped": true, "qualifyingLines": 3, "iqrDeg": -1.0, "medianAngleDeg": 5.05816650390625, "evidenceString": "Arm alpha N delta: Cohort beta 20 18%", "expected": "Arm: Cohort; N: 23; Delta: 18%" },
  { "caseId": "pdf-renderer-probe", "sdkInt": 36, "pdfOpened": true, "textApiMethodFound": true, "extractedTextNonEmpty": true, "notes": "getTextContents() returned 1 items on SDK 36." }
]
```
