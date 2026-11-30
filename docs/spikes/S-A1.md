# S-A1 — Android PREVIEW -> STABLE Tier Cascade & Airplane Mode

- **Execution Mode:** `LIVE_ANDROID_DEVICE`
- **Outcome:** **PARTIAL (`PREVIEW` 10/10 offline `ON_DEVICE` verified; `STABLE` remains `DOWNLOADABLE` -> fallback gate active pending `STABLE` weight verification)**
- **Feature Flag:** `spike_s_a1_primary = false`
- **Target Record:** `/docs/spikes/S-A1.md`
- **Summary:** Resolved tier=`PREVIEW` (`previewStatus=AVAILABLE`, `stableStatus=DOWNLOADABLE`); `TriageV1` rejected with `-110` (`ClaimTypeG` enum); `schemaUsed=TriageFlatV1` achieved `10/10` `ON_DEVICE` responses in `airplaneModeOn=true` (`smokeMode=false`), while `STABLE` remains `DOWNLOADABLE` (requiring Wi-Fi weight download verification before `R1-E` `android_aicore_stable`).
- **Pass Criterion:** Resolved tier recorded (`PREVIEW` expected to fail with AICore error 606); Airplane Mode: `STABLE` **10/10** with `inferenceSource = ON_DEVICE` (`07` §1.4).
- **Fallback Action:** `STABLE` fails offline -> `android_aicore_stable` is not benchmarked; the Pocket Ledger keeps OCR, deterministic Select-row matching and L0; O1 and Stage 2 are disabled; the phone demonstration shows deterministic printed-source support only. Names differ -> use the builder API of the pinned SDK (`07` §1.4). *(Observed nuance: unlike the `[F, team measurement]` note in `00` §6.1, AICore `versionCode=545582` on this Xiaomi 15T Pro resolved `PREVIEW` as `AVAILABLE` offline and left `STABLE` as `DOWNLOADABLE`.)*
- **Duration (ms):** `28531`

## Environment

- **Device / SoC:** `Xiaomi 2506BPN68G` (SoC: `MT6991`)
- **Android OS:** Android `16` (SDK `36`), `Airplane Mode=true`
- **AICore / Model:** `installed=true`, `versionName=26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`, `versionCode=545582`, `baseModelName=n/a` (`nano-v4-fast` per `S-N4`)
- **Firebase Config:** `hasGoogleServicesJson=true`, `firebaseAppInitialized=true`
- **Pinned SDKs:** `firebaseBom=35.2.0`, `firebaseAi=18.2.0`, `firebaseAiOndevice=16.0.0-beta08`, `firebaseAiKsp=17.0.0`, `mlkitTextRecognition=16.0.1`, `room=2.8.5`
- **Recorded At:** `2026-11-28T14:50:44.740Z`

## Platform Observation (`PREVIEW` vs `STABLE`)

On this Xiaomi 15T Pro with AICore `versionCode=545582` (`26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`), the `PREVIEW -> STABLE` cascade resolved immediately on `PREVIEW` (`OnDeviceModelStatus.AVAILABLE`, 4,412 ms `ON_DEVICE`), while `STABLE` reported `OnDeviceModelStatus.DOWNLOADABLE`. All `10/10` Airplane Mode calls executed offline with `inferenceSource = ON_DEVICE`. Because `TriageV1` (enum `ClaimTypeG`) failed with `ErrorCode -110` (`S-A2`), `AndroidSpikeRunner` recorded `spike_s_a1_primary = false` (`triageV1Supported=false`) while confirming `10/10` offline `ON_DEVICE` execution using `TriageFlatV1`.

## Measurements

| Metric | Value |
|---|---|
| `resolvedTier` | `PREVIEW` |
| `previewStatus` | `AVAILABLE` |
| `stableStatus` | `DOWNLOADABLE` |
| `schemaUsed` | `TriageFlatV1` |
| `triageV1Supported` | `false` |
| `onDeviceSuccesses` | `10` |
| `totalCalls` | `10` |
| `fullCountMet` | `true` |
| `airplaneModeOn` | `true` |
| `onDeviceConfigClass` | `com.google.firebase.ai.OnDeviceConfig` |
| `onDeviceModelOptions` | `PREVIEW,PREVIEW_FAST,STABLE` |
| `triageV1ProbeErrorClass` | `com.google.firebase.ai.type.FirebaseAIOnDeviceUnknownException` |
| `triageV1ProbeErrorCode` | `-110` |
| `triageV1ProbeErrorMessage` | `[ErrorCode -110] Caught IllegalArgumentException or NullPointerException: Invalid arguments were provided to the request.` |

## Manual Verification Checklist

- [x] **sa1-airplane:** Confirmed `S-A1` executed in Airplane Mode on Xiaomi 15T Pro with `10/10` `ON_DEVICE` responses.

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-A1` | `04 §5.2.1`, `07 §1.4` | PARTIAL (`PREVIEW` `10/10 ON_DEVICE` Airplane Mode with `TriageFlatV1`; `STABLE` still `DOWNLOADABLE` -> fallback gate `spike_s_a1_primary = false` active until `STABLE` weight download verified offline) | `/docs/spikes/S-A1.md` (`LIVE_ANDROID_DEVICE`) |

## Raw Samples (JSON)

```json
[
  {
    "phase": "tier_cascade",
    "tier": "PREVIEW",
    "success": true,
    "inferenceSource": "ON_DEVICE",
    "errorClass": "none",
    "errorMessage": "none",
    "latencyMs": 4412
  },
  {
    "phase": "primary_schema_probe",
    "schemaId": "TriageV1",
    "tier": "PREVIEW",
    "success": false,
    "inferenceSource": "NONE",
    "latencyMs": 25,
    "errorClass": "com.google.firebase.ai.type.FirebaseAIOnDeviceUnknownException",
    "errorCode": "-110",
    "errorMessage": "[ErrorCode -110] Caught IllegalArgumentException or NullPointerException: Invalid arguments were provided to the request.",
    "rootCause": "java.lang.IllegalArgumentException: ClaimTypeG is neither a registered @Generable type nor a directly supported basic type (String, Int, Boolean, etc.)."
  },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 0, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2365, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 1, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2376, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 2, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2369, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 3, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2370, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 4, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2413, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 5, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2368, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 6, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2428, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 7, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2418, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 8, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2377, "errorClass": "none", "errorCode": "none", "errorMessage": "none" },
  { "phase": "offline_triage", "schemaUsed": "TriageFlatV1", "tier": "PREVIEW", "callIndex": 9, "success": true, "inferenceSource": "ON_DEVICE", "latencyMs": 2423, "errorClass": "none", "errorCode": "none", "errorMessage": "none" }
]
```
