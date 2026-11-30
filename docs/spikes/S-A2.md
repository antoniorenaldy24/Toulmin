# S-A2 — Android @Generable + KSP + generateObject (Pre-decode)

- **Execution Mode:** `LIVE_ANDROID_DEVICE`
- **Outcome:** **FAIL** (fallback permanently adopted per `07` §1.1 & §1.4)
- **Feature Flag:** `spike_s_a2_primary = false`
- **Target Record:** `/docs/spikes/S-A2.md`
- **Summary:** Resolved tier=`PREVIEW`; tested 5 primary `@Generable` schemas (`TriageV1`, `VerdictV1`, `VerdictV1_cap30`, `B5CheckV1`, `O2PhysicalExtractV1`) x `3` calls (`smokeMode=true`); `allSchemasPassed=false` (15/15 failed with `[ErrorCode -110]` due to nested lists / enum properties in `firebase-ai-ondevice` `16.0.0-beta08`); `flatFallback=12/12 ON_DEVICE`, `textJsonFallback=14/15 ON_DEVICE` (`B5CheckV1` `3/3`, `1` transient `9-BUSY` on `O2PhysicalExtractV1` call 2 before `71554ec` backoff fix). Subsequent full `S-A3` (`30` calls/schema) proved `30/30` on `TriageFlatV1`, `VerdictFlatV1` (cap40 & cap30), `B5CheckV1_text_json`, and `O2PhysicalExtractFlatV1`.
- **Pass Criterion:** `20/20` decode per schema, nested lists & enums accepted, `inferenceSource` readable, versions pinned in `gradle/libs.versions.toml` (`07` §1.4).
- **Fallback Action:** Use flat schemas (`TriageFlatV1`, `VerdictFlatV1`, `O2PhysicalExtractFlatV1`) with L0 string validation and `generateContent` JSON fallback (`B5CheckV1`) + description-only `@Guide`.
- **Duration (ms):** `125997`

## Environment

- **Device / SoC:** `Xiaomi 2506BPN68G` (SoC: `MT6991`)
- **Android OS:** Android `16` (SDK `36`), `Airplane Mode=false`
- **AICore / Model:** `installed=true`, `versionName=26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`, `versionCode=545582`, `baseModelName=n/a` (`nano-v4-fast` per `S-N4`)
- **Firebase Config:** `hasGoogleServicesJson=true`, `firebaseAppInitialized=true`
- **Pinned SDKs (`apps/android/gradle/libs.versions.toml`):** `firebaseBom=35.2.0`, `firebaseAi=18.2.0`, `firebaseAiOndevice=16.0.0-beta08`, `firebaseAiKsp=17.0.0`, `mlkitTextRecognition=16.0.1`, `room=2.8.5`
- **Recorded At:** `2026-11-28T14:43:34.694Z`

## Measurements

| Metric | Value |
|---|---|
| `resolvedTier` | `PREVIEW` |
| `previewStatus` | `AVAILABLE` |
| `stableStatus` | `DOWNLOADABLE` |
| `callsPerSchema` | `3` |
| `smokeMode` | `true` |
| `TriageV1_decoded` | `0` |
| `TriageV1_onDevice` | `0` |
| `TriageFlatV1_fallback_ok` | `true` |
| `TriageV1_flat_fallback_passed` | `3` |
| `TriageV1_flat_fallback_onDevice` | `3` |
| `TriageV1_flat_fallback_total` | `3` |
| `TriageV1_text_json_passed` | `3` |
| `TriageV1_text_json_onDevice` | `3` |
| `TriageV1_text_json_total` | `3` |
| `VerdictV1_decoded` | `0` |
| `VerdictV1_onDevice` | `0` |
| `VerdictFlatV1_fallback_ok` | `true` |
| `VerdictV1_flat_fallback_passed` | `3` |
| `VerdictV1_flat_fallback_onDevice` | `3` |
| `VerdictV1_flat_fallback_total` | `3` |
| `VerdictV1_text_json_passed` | `3` |
| `VerdictV1_text_json_onDevice` | `3` |
| `VerdictV1_text_json_total` | `3` |
| `VerdictV1_cap30_decoded` | `0` |
| `VerdictV1_cap30_onDevice` | `0` |
| `VerdictV1_cap30_flat_fallback_passed` | `3` |
| `VerdictV1_cap30_flat_fallback_onDevice` | `3` |
| `VerdictV1_cap30_flat_fallback_total` | `3` |
| `VerdictV1_cap30_text_json_passed` | `3` |
| `VerdictV1_cap30_text_json_onDevice` | `3` |
| `VerdictV1_cap30_text_json_total` | `3` |
| `B5CheckV1_decoded` | `0` |
| `B5CheckV1_onDevice` | `0` |
| `B5CheckV1_text_json_passed` | `3` |
| `B5CheckV1_text_json_onDevice` | `3` |
| `B5CheckV1_text_json_total` | `3` |
| `O2PhysicalExtractV1_decoded` | `0` |
| `O2PhysicalExtractV1_onDevice` | `0` |
| `O2PhysicalExtractFlatV1_fallback_ok` | `true` |
| `O2PhysicalExtractV1_flat_fallback_passed` | `3` |
| `O2PhysicalExtractV1_flat_fallback_onDevice` | `3` |
| `O2PhysicalExtractV1_flat_fallback_total` | `3` |
| `O2PhysicalExtractV1_text_json_passed` | `2` |
| `O2PhysicalExtractV1_text_json_onDevice` | `2` |
| `O2PhysicalExtractV1_text_json_total` | `3` |
| `rawJsonExposedCalls` | `0` |
| `keyOrderOkCalls` | `0` |
| `totalPrimaryCalls` | `15` |
| `flatFallbackTested` | `4` |
| `flatFallbackPassed` | `4` |
| `flatFallbackPassCalls` | `12` |
| `flatFallbackTotalCalls` | `12` |
| `textJsonFallbackTested` | `5` |
| `textJsonFallbackPassed` | `4` |
| `textJsonFallbackPassCalls` | `14` |
| `textJsonFallbackTotalCalls` | `15` |
| `pinned_firebaseBom` | `35.2.0` |
| `pinned_firebaseAi` | `18.2.0` |
| `pinned_firebaseAiOndevice` | `16.0.0-beta08` |
| `pinned_firebaseAiKsp` | `17.0.0` |
| `pinned_mlkitTextRecognition` | `16.0.1` |
| `pinned_room` | `2.8.5` |

## Key Findings

1. **Annotation package (`S-A2` (a)):** `com.google.firebase.ai.annotations` (`@Generable`, `@Guide`) compiles with KSP `17.0.0` and empty `companion object`.
2. **Enums & nested `@Generable` (`S-A2` (b)):** Rejected at runtime by `firebase-ai-ondevice:16.0.0-beta08` with `[ErrorCode -110]` (`IllegalArgumentException: ClaimTypeG / VerdictG / B5VerdictG / PhysicalKindG is neither a registered @Generable type nor a directly supported basic type`). Flat schemas (`TriageFlatV1`, `VerdictFlatV1`, `O2PhysicalExtractFlatV1`) with `generateObject` and `B5CheckV1` with `generateContent` JSON decoding succeed (`12/12` flat, `3/3` B5 text-JSON; corroborated `30/30` per schema in `S-A3`).
3. **`@Guide` range params (`S-A2` (c)):** Description-only `@Guide` used with L0 range validation.
4. **Raw JSON & key order:** `OnDeviceGenerativeModelProvider.generateObject()` returns a synthetic `GenerateContentResponse` with empty candidate text (`""`), so raw JSON is not exposed by `generateObject` (`rawJsonExposedCalls=0` for primary; note `S-A2` run logged `rawJsonExposed=true, keyOrderOk=false` on `flat_fallback` before commit `71554ec` normalized blank `rawText` to `null`); `generateContent` text-JSON responses expose raw JSON and passed `keyOrderOk=true` on all `14` successful responses.
5. **Pre-decode Freeze Note:** Because `spike_s_a2_primary = false` is a definitive failure on `firebase-ai-ondevice:16.0.0-beta08` (`15/15` `-110` rejections), `S-A2` was not re-run at `20` calls/schema in `smokeMode=false` for the failing primary schemas; the flat + text-JSON fallback path was subsequently validated at `30` calls/schema (`150/150`) in `S-A3`.

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-A2` | `00 §6.2`, `04 §2.1`, `04 §2.2`, `04 §5.2.1`, `07 §1.4` | FAIL -> Use flat schemas (`TriageFlatV1`, `VerdictFlatV1`, `O2PhysicalExtractFlatV1`) with L0 string validation and `generateContent` JSON fallback (`B5CheckV1`). (`spike_s_a2_primary = false`) | `/docs/spikes/S-A2.md` (`LIVE_ANDROID_DEVICE`) |

## Raw Samples (JSON)

Representative samples from the live Xiaomi 15T Pro run (`42` total samples in export):

```json
[
  {
    "phase": "primary_generateObject",
    "schemaId": "TriageV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": false,
    "inferenceSource": "NONE",
    "rawJsonExposed": false,
    "keyOrderOk": false,
    "latencyMs": 21,
    "errorClass": "com.google.firebase.ai.type.FirebaseAIOnDeviceUnknownException",
    "errorCode": "-110",
    "errorMessage": "[ErrorCode -110] Caught IllegalArgumentException or NullPointerException: Invalid arguments were provided to the request.",
    "rootCause": "java.lang.IllegalArgumentException: ClaimTypeG is neither a registered @Generable type nor a directly supported basic type (String, Int, Boolean, etc.)."
  },
  {
    "phase": "flat_fallback",
    "sourcePrimarySchema": "TriageV1",
    "schemaId": "TriageFlatV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": true,
    "inferenceSource": "ON_DEVICE",
    "latencyMs": 2501,
    "errorClass": "none"
  },
  {
    "phase": "primary_generateObject",
    "schemaId": "VerdictV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": false,
    "errorCode": "-110",
    "rootCause": "java.lang.IllegalArgumentException: VerdictG is neither a registered @Generable type nor a directly supported basic type (String, Int, Boolean, etc.)."
  },
  {
    "phase": "flat_fallback",
    "sourcePrimarySchema": "VerdictV1",
    "schemaId": "VerdictFlatV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": true,
    "inferenceSource": "ON_DEVICE",
    "latencyMs": 3808,
    "errorClass": "none"
  },
  {
    "phase": "primary_generateObject",
    "schemaId": "B5CheckV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": false,
    "errorCode": "-110",
    "rootCause": "java.lang.IllegalArgumentException: B5VerdictG is neither a registered @Generable type nor a directly supported basic type (String, Int, Boolean, etc.)."
  },
  {
    "phase": "generate_content_json",
    "sourcePrimarySchema": "B5CheckV1",
    "schemaId": "B5CheckV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": true,
    "inferenceSource": "ON_DEVICE",
    "rawJsonExposed": true,
    "keyOrderOk": true,
    "latencyMs": 3280
  },
  {
    "phase": "primary_generateObject",
    "schemaId": "O2PhysicalExtractV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": false,
    "errorCode": "-110",
    "rootCause": "java.lang.IllegalArgumentException: PhysicalKindG is neither a registered @Generable type nor a directly supported basic type (String, Int, Boolean, etc.)."
  },
  {
    "phase": "flat_fallback",
    "sourcePrimarySchema": "O2PhysicalExtractV1",
    "schemaId": "O2PhysicalExtractFlatV1",
    "tier": "PREVIEW",
    "callIndex": 0,
    "success": true,
    "inferenceSource": "ON_DEVICE",
    "latencyMs": 2734,
    "errorClass": "none"
  },
  {
    "phase": "generate_content_json",
    "sourcePrimarySchema": "O2PhysicalExtractV1",
    "schemaId": "O2PhysicalExtractV1",
    "tier": "PREVIEW",
    "callIndex": 2,
    "success": false,
    "inferenceSource": "NONE",
    "latencyMs": 8,
    "errorClass": "com.google.firebase.ai.type.FirebaseAIOnDeviceUnknownException",
    "errorCode": "9",
    "errorMessage": "[ErrorCode 9] Request cannot be processed. Either your app is out of usage quota (try again later) or the request is from disallowed background usage (use the API while the app is in the foreground).",
    "rootCause": "com.google.android.gms.internal.mlkit_genai_prompt.zzeb: AICore failed with error type 2-INFERENCE_ERROR and error code 9-BUSY: Inference failed."
  }
]
```
