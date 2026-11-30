# Toulmin Phase 0B Spike Resolution Ledger (`RESOLUTION.md`)

- **Ledger Scope:** Authoritative Phase 0B local device/browser verification (Web on Windows PC Chrome 158; Android on Xiaomi 15T Pro) + explicit `PENDING_BLAZE` gate tracking for all Cloud/Blaze-dependent checks.
- **Freeze Integrity:** All three freeze scopes remain untouched (`tier_a_ts`, `tier_b_ts`, `tier_a`). Zero mocked contract-test outputs or fabricated metrics are recorded in `docs/spikes/`.
- **Hardware Coverage:**
  - **Web Primary:** Windows PC (AMD Ryzen 7), `Win32`, Chrome `158.0.8127.89`, `nano_v3_gpu_component` `2025.8.8.1141`, preview build commit `7e05057` (`vite preview`).
  - **Android Primary:** Xiaomi 15T Pro (`Xiaomi 2506BPN68G` / `MT6991`), Android 16 (SDK 36), AICore `versionCode=545582`, `26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`, `baseModelName=nano-v4-fast`, commits `71554ec` (`S-A3` official) and Phase 0B official Airplane/Wi-Fi verification.
  - **Blaze Gate:** Google Cloud billing (Blaze plan) activation is currently pending support ticket review; all staging/cloud/Auth/iOS-cloud checks are recorded as `PENDING_BLAZE`.

---

## 1. Complete Spike & Backend Status Register (`07` §1.2–§1.5)

| ID | Platform / Class | Status | Feature Flag (`spike_<id>_primary`) | Summary & Adopted Behaviour | Record |
|---|---|---|---|---|---|
| **`S-W1`** | Web (Runtime) | **`PASS`** | `true` | `10/10 ON_DEVICE`, `10/10 systemInstruction` honoured, `HybridParams` exported; pre-export live `downloadable` session observed `1800` numeric progress callbacks (Batch 1/2 archives captured cached `available` state; `Batch 1` transient reload/semantic miss noted for Phase 2 hardening) | [S-W1.md](./S-W1.md) |
| **`S-W2`** | Web (Runtime) | **`PASS`** | `true` | `50/50` structured responses preserved canonical schema key order under `responseConstraint` | [S-W2.md](./S-W2.md) |
| **`S-W3`** | Web (**Pre-decode**) | **`PASS`** | `true` | `measureContextUsage` / `inputQuota` (`contextWindow=9216`) readable; `omitResponseConstraintInput` forwarded (`13.22%` prefill drop); `stage1Prompt80TokensBare=1641`, `stage1RecommendedCeiling=1806` | [S-W3.md](./S-W3.md) |
| **`S-W4`** | Web (**Pre-decode** cap / Runtime deadline) | **`PASS`** | `true` | `30` calls/schema completed (`Batch 1`); `VerdictV1` `p95=4465.9 ms`, `p99=4498.2 ms` (`tSessionEstMs=200.7`, `tPrefillMedianMs=1142.55`, `tDecodeMedianMs=3077.1`) -> **`reasoning_word_cap=40`** kept, **`l1_deadline_ms.web=20000`**; `abortOutcome=ABORTED_IN_STREAM`; `Batch 2` tab-reuse `kErrorUnknown` (>213 calls / ~86 min) recorded for Phase 2 session recycling | [S-W4.md](./S-W4.md) |
| **`S-W5`** | Web (**Pre-decode**) | **`PASS`** | `true` | `pdfjs-dist 4.10.38` (`module_worker`) dropped `3/3` hidden/invisible/white-on-white text cases cleanly | [S-W5.md](./S-W5.md) |
| **`S-W6`** | Web Staging (Runtime) | **`PENDING_BLAZE`** | `false` | Local `vite preview` (`3/3` checks) passed (`default`, `toulmin-html`, `toulmin-worker`, `toulmin-loader`, Blob iframe); staging `toulmin-staging` + `cspReportStaging` + live reCAPTCHA + `/rw` CORS **`PENDING_BLAZE`** | [S-W6.md](./S-W6.md) |
| **`S-W7`** | Web Fallback (Runtime) | **`PENDING_BLAZE`** | `false` | Isolated Chrome 158 (`#prompt-api=Disabled`, substituting for hardware-failed ThinkPad) verified `unsupported` / `API_MISSING` / `reasonCopy` / `0` cloud calls; `PREFER_ON_DEVICE -> IN_CLOUD` consent flow **`PENDING_BLAZE`** | [S-W7.md](./S-W7.md) |
| **`S-W9`** | Web (`PREFER_IN_CLOUD`) | **`PENDING_BLAZE`** | `false` | Online `googleSearch` cloud path vs offline `responseConstraint` fallback **`PENDING_BLAZE`** | [S-W9.md](./S-W9.md) |
| **`S-W10`** | Web (**Pre-decode** item (a) / Runtime (b)–(f)) | **Item (a)-(b) `PASS` / (c)-(f) `FAIL` -> Fallback Adopted** | `false` | Item (a) `30/30` constrained decoding (`maxLength`, `maxItems`, `enum`) verified; item (b) `10/10` runaway prompts terminated (`maxSettleMs=3988.3 <= 20000`); **`IMMEDIATE` slot release not safely proven -> `l1_slot_release = ON_SETTLE`** | [S-W10.md](./S-W10.md) |
| **`S-L2`** | Cloud L2 (Runtime) | **`PENDING_BLAZE`** | `false` | Single-call `googleSearch + responseSchema` vs text-JSON fallback + `thinkingLevel: "LOW"` cost benchmark on `gemini-3.8-flash` **`PENDING_BLAZE`** | [S-L2.md](./S-L2.md) |
| **`S-RP`** | Cross-Platform Replay Protection | **Partial (`Android bundledSample PASS` / Cloud `PENDING_BLAZE`)** | `false` | Android `bundledSample` verified `firebaseBom=35.2.0 >= 34.14.0`, `appCheckCorePresent=false`, `debugClassesCount=0`; live limited-use App Check token latency, replay rejection, and Auth App Check **`PENDING_BLAZE`** | [S-RP.md](./S-RP.md) |
| **`S-SC`** | Cloud FinOps (Runtime) | **`PENDING_BLAZE`** | `false` | Service spend caps (`AI Logic US$60`, `Cloud Functions US$40`) and Pub/Sub alerts **`PENDING_BLAZE`** | [S-SC.md](./S-SC.md) |
| **`S-N4`** | Cross-Platform Model Versions | **`PASS`** | `true` | Web: `chrome://on-device-internals` -> `nano_v3_gpu_component` `2025.8.8.1141`. Android: `getBaseModelName()` callable -> `nano-v4-fast` (AICore `545582`, `26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`) | [S-N4.md](./S-N4.md) |
| **`S-A1`** | Android (Runtime) | **Partial (`PREVIEW` 10/10 verified; `STABLE` still `DOWNLOADABLE`)** | `false` | `OnDeviceConfig` validated (`PREVIEW` works `10/10 ON_DEVICE` in Airplane Mode with `TriageFlatV1`); **`STABLE` reported `DOWNLOADABLE`** (not yet downloaded/verified offline) and `TriageV1` returned `-110` -> strict fallback `spike_s_a1_primary=false` retained until `STABLE` offline weights are downloaded & verified (`android_aicore_preview` is `B only` per `04` §6.1) | [S-A1.md](./S-A1.md) |
| **`S-A2`** | Android (**Pre-decode**) | **`FAIL` -> Flat/Text-JSON Fallback Adopted** | `false` | Primary `15/15` `-110` on enums/nested lists (`TriageV1`, `VerdictV1`, `B5CheckV1`, `O2PhysicalExtractV1`). **`generateObject_flat_fallback` (`12/12`) + `B5CheckV1_text_json` (`3/3`) adopted** (`textJson` overall `14/15`). Pinned: `firebaseBom=35.2.0`, `firebaseAi=18.2.0`, `firebaseAiOndevice=16.0.0-beta08`, `firebaseAiKsp=17.0.0`, `mlkitTextRecognition=16.0.1`, `room=2.8.5` | [S-A2.md](./S-A2.md) |
| **`S-A3`** | Android (Runtime) | **Verified on `PREVIEW` (`commit 71554ec`; `STABLE` pending Wi-Fi download)** | `true` | `30` calls/schema on `PREVIEW` (`150/150` logical successes with `344` sequential BUSY retries / `232360 ms` wait); `VerdictFlatV1` `cap40 p95=4717.0 ms` vs `cap30 p95=4807.0 ms` -> **`reasoning_word_cap=40`**, **`l1_deadline_ms.android=30000`**; streaming `t_prefill=715 ms`, `t_decode=5303 ms`; quota burst `0/200` (`errorCode=9` raw capture). *(`STABLE` re-verification required before Phase 1 `R1-E` `android_aicore_stable`)* | [S-A3.md](./S-A3.md) |
| **`S-A4`** | Android (**Pre-decode** O2) | **`PASS`** | `true` | Offline bundled ML Kit (`selectRowAccuracy=1.0`, `anglePopulatedCount=20/20`, `tiltedRejected=6/6`, `cleanRejected=0/10`, `shortAccepted=4/4`, `shortIqrSkipped=4/4`); `PdfRenderer` text APIs present & non-empty | [S-A4.md](./S-A4.md) |
| **`S-A5`** | Android `bundledSample` Zero-Egress | **`PASS`** | `true` | Airplane Mode + Wi-Fi ON verified `uidTxDeltaBytes=0` & `uidRxDeltaBytes=0` (`netstats` diff), `@Fts4` `20/20` hits, `forbiddenNetworkClassCount=0`, `debugClassCount=0` | [S-A5.md](./S-A5.md) |
| **`S-P2`** | iOS Text-JSON | **`PENDING_BLAZE`** | `false` | Target: `>= 45/50` (`>= 90%`) on iPhone 13 Pro Max (`iOS 26.2`) | [S-P2.md](./S-P2.md) |
| **`S-P3`** | iOS `HybridModel` | **`PENDING_BLAZE`** | `false` | Target: `10/10` `IN_CLOUD` fallback + `modelVersion` capture on iPhone 13 Pro Max | [S-P3.md](./S-P3.md) |
| **`S-P4`** | iOS App Check | **`PENDING_BLAZE`** | `false` | Target: App Attest with DeviceCheck fallback on staging | [S-P4.md](./S-P4.md) |
| **`BE-1..BE-5`** | Cloud Backend & IAM | **`PENDING_BLAZE`** | N/A | All 5 backend staging checks (`X-Forwarded-For`, biblio/licence APIs, App Check Auth + replay, IAM `oaParse`/`doi.org`, Phase 2 Direct VPC Egress) | [BACKEND.md](./BACKEND.md) |

---

## 2. `VERIFY-AT-SPIKE` Marker Location -> Resolution Table (`00`, `02`, `04`, `05`, `06`)

| Spike ID | Marker Location(s) | Marker Question | Outcome / Resolution | Source Record |
|---|---|---|---|---|
| **`S-W1`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:599`, `:1075` | `systemInstruction` honoured on device; `initializeDeviceModel` progress callback numeric vs object; exported `HybridParams` type | **`PASS` (Primary):** `systemInstruction` honoured `10/10` (Batch 2); `HybridParams` exported; pre-export live `downloadable` session observed `1800` numeric callbacks (Batch 1/2 exports recorded cached `available`) | [S-W1.md](./S-W1.md) |
| **`S-W2`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:154` | Chrome Prompt API top-level JSON key order preserved under `responseConstraint` | **`PASS` (Primary):** `50/50` responses preserved canonical schema key ordering (`100%`) | [S-W2.md](./S-W2.md) |
| **`S-W3`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:101` | `inputQuota` readable; `omitResponseConstraintInput` forwarded; measured token counts for 80-word Stage 1 prompts | **`PASS` (Primary):** `measureContextUsage` / `inputQuota` (`9216`) readable; `omitResponseConstraintInput` forwarded (`13.22%` prefill savings); `stage1Prompt80TokensBare=1641`, **`stage1RecommendedCeiling=1806`** | [S-W3.md](./S-W3.md) |
| **`S-W4`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:75` | Per-call abort behaviour; `p99` deadline setting; `40` vs `30` reasoning-word cap latency decision | **`PASS` (Primary):** `abortOutcome=ABORTED_IN_STREAM`; **`reasoning_word_cap=40`** (`VerdictV1 p95=4465.9 ms`, `p99=4498.2 ms`); **`l1_deadline_ms.web=20000`** | [S-W4.md](./S-W4.md) |
| **`S-W5`** | `docs/spec/02_L0_TIER_A_PRE_DECODE.md:775` | pdf.js `>= 4.2.67` hidden/invisible/white-on-white text detection surface | **`PASS` (Primary):** `pdfjs-dist 4.10.38` operator list & fill-state detection dropped `3/3` hidden-text cases | [S-W5.md](./S-W5.md) |
| **`S-W6`** | `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md:203` | Production CSP + Trusted Types (`default`, `toulmin-html`, `toulmin-worker`, `toulmin-loader`), reCAPTCHA App Check, Blob iframe, Storage CORS in `toulmin-staging` | **`PENDING_BLAZE` (Partial local pass):** `vite preview` checks `3/3` passed; staging hosting + live `cspReportStaging` + Storage CORS deferred to Blaze | [S-W6.md](./S-W6.md) |
| **`S-W9`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:948` | `PREFER_IN_CLOUD` with `tools: [{ googleSearch: {} }]` in `inCloudParams` + on-device `responseConstraint` | **`PENDING_BLAZE`:** Deferred until Blaze activation enables live cloud grounding | [S-W9.md](./S-W9.md) |
| **`S-W10`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:62`, `:91` | Slot release mode (`IMMEDIATE` vs `ON_SETTLE`); Chrome constrained decoding (`maxLength`, `maxItems`, `enum`) & stream abort/settle behaviour | **Partial (`Pre-decode PASS` / `Fallback ON_SETTLE` adopted):** Item (a) constrained decoding passed `30/30` and item (b) runaway passed `10/10`; **`l1_slot_release = ON_SETTLE`** adopted | [S-W10.md](./S-W10.md) |
| **`S-L2`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:741` | `gemini-3.8-flash` `googleSearch` + `responseSchema` validity & `thinkingConfig: { thinkingLevel: "LOW" }` compatibility | **`PENDING_BLAZE`:** Deferred until Blaze activation enables `gemini-3.8-flash` calls | [S-L2.md](./S-L2.md) |
| **`S-RP`** | `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md:653`, `:668` | Replay-protected App Check limited-use tokens, Auth App Check enforcement, large payload behaviour | **`PENDING_BLAZE` (Android local boundary PASS):** `bundledSample` verified zero App Check/network (`S-A5`/`S-RP`); Cloud/Web/iOS staging probes deferred to Blaze | [S-RP.md](./S-RP.md) |
| **`S-SC`** | `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md:532` | Service spend cap behaviour (`AI Logic US$60`, `Cloud Functions US$40`) + Pub/Sub billing alerts | **`PENDING_BLAZE`:** Deferred until Blaze billing account and budgets are active | [S-SC.md](./S-SC.md) |
| **`S-N4`** | `docs/spec/00_MASTER_CONTRACT.md:458`, `04_AI_RUNTIME_PROMPTS_AND_L3.md:1366` | `getBaseModelName()` callable alongside Firebase AI Logic on-device SDK on Xiaomi 15T Pro; Web model version recorded manually | **`PASS` (Primary):** Android returned `nano-v4-fast`; Web recorded manually from `chrome://on-device-internals` as `nano_v3_gpu_component` `2025.8.8.1141` | [S-N4.md](./S-N4.md) |
| **`S-A1`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:1341` | Exact `OnDeviceConfig` API surface and `PREVIEW` / `STABLE` Airplane Mode cascade | **Partial (`PREVIEW` verified; `STABLE` `DOWNLOADABLE`):** `OnDeviceConfig` verified; Airplane `PREVIEW` `TriageFlatV1` passed `10/10 ON_DEVICE`; `spike_s_a1_primary=false` retained (`STABLE` weights not yet cached offline) | [S-A1.md](./S-A1.md) |
| **`S-A2`** | `docs/spec/00_MASTER_CONTRACT.md:472`, `04_AI_RUNTIME_PROMPTS_AND_L3.md:155`, `:259`, `:1365` | Pinned SDK versions; `@Generable` enums/nested lists & `@Guide`; `generateObject` signature & `inferenceSource`; key order | **`FAIL` -> Fallback Adopted (`spike_s_a2_primary=false`):** Primary `15/15` `-110` on enums/nested lists -> **`generateObject_flat_fallback` (`12/12`) + `B5CheckV1_text_json` (`3/3`)** adopted; SDKs pinned (`18.2.0` / `16.0.0-beta08` / `17.0.0`) | [S-A2.md](./S-A2.md) |
| **`S-A3`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:79` | Android latency split, output token caps, `p99` -> `l1_deadline_ms`, `40` vs `30` reasoning cap, and AICore quota error codes | **Verified on `PREVIEW` (commit `71554ec`; `STABLE` pending Wi-Fi download):** **`reasoning_word_cap=40`** (`cap40 p95=4717.0 ms` vs `cap30 p95=4807.0 ms`), **`l1_deadline_ms.android=30000`**, `sequential_busy_retries=344`, raw burst captured `FirebaseAIOnDeviceUnknownException` (`errorCode=9`) `0/200` | [S-A3.md](./S-A3.md) |
| **`S-A4`** | `docs/spec/06_CLIENTS_UI_AND_MONOREPO.md:553`, `:635` | Bundled ML Kit OCR offline `Line.angle` / `cornerPoints`, capture gate, Select-row accuracy (10 photos), and `PdfRenderer` text APIs | **`PASS` (Primary):** `selectRowAccuracy=1.0`, `tiltedRejected=6/6`, `shortIqrSkipped=4/4`, `anglePopulatedCount=20/20`, `PdfRenderer` text APIs verified | [S-A4.md](./S-A4.md) |
| **`S-A5`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:1435` | `bundledSample` zero-Firebase-network proof (Airplane + Wi-Fi ON) and Room `@Fts4` evidence store | **`PASS` (Primary):** `uidTxDeltaBytes=0`, `uidRxDeltaBytes=0` in Airplane Mode & Wi-Fi ON, `@Fts4` `20/20` hits, `0` forbidden network/debug classes | [S-A5.md](./S-A5.md) |
| **`S-P3`** | `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md:1480` | iPhone 13 Pro Max `HybridModel` `IN_CLOUD` fallback & `modelVersion` strings | **`PENDING_BLAZE`:** Deferred to physical iPhone 13 Pro Max run after Blaze activation | [S-P3.md](./S-P3.md) |
| **`BE-2`** | `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md:304`, `:313`, `:318`, `:363`, `:561` | OpenAlex/Crossref/Retraction Watch/Europe PMC/Unpaywall/arXiv OAI-PMH staging connector checks | **`PENDING_BLAZE`:** Deferred until `toulmin-staging` Blaze deployment | [BACKEND.md](./BACKEND.md) |
| **`BE-4`** | `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md:325` | `oaParse` / `oaParseJudge` private IAM + `doi.org` handle API codes | **`PENDING_BLAZE`:** Deferred until `toulmin-staging` Blaze deployment | [BACKEND.md](./BACKEND.md) |

---

## 3. Pre-Decode Freeze Readiness & Resolved Runtime Constants

### 3.1 Phase 0 Pre-Decode Marker Summary (Tier A Freeze Gate)
Every Tier A / pre-decode marker in `00` §3.3 has been verified locally on target hardware without any cloud blocker:
- **`S-W3` (Web input budgeting):** **Resolved (Primary).** `stage1RecommendedCeiling = 1806`, `omitResponseConstraintInput = true` (`13.22%` prefill drop), `contextWindow = 9216`.
- **`S-W4` + `S-A3` (Reasoning word cap):** **Resolved (`40` words retained).** Web `VerdictV1` (`p95 = 4465.9 ms`, `p99 = 4498.2 ms`) and Android `VerdictFlatV1` (`PREVIEW` tier: `cap40 p95 = 4717.0 ms` vs `cap30 p95 = 4807.0 ms`; re-verify under `STABLE` once downloaded) both confirm **`reasoning_word_cap = 40`**.
- **`S-W5` (Web pdf.js hidden-text guard):** **Resolved (Primary).** `pdfjs-dist 4.10.38` drops `3/3` hidden-text classes.
- **`S-W10` item (a) (Web constrained decoding):** **Resolved (Primary).** `30/30` cases enforced `maxLength`, `maxItems`, and `enum` before decode end.
- **`S-A2` (Android schemas & SDK pins):** **Resolved (Flat + Text-JSON Fallback Adopted).** `generateObject_flat_fallback` for `TriageFlatV1`, `VerdictFlatV1`, and `O2PhysicalExtractFlatV1`, plus `B5CheckV1_text_json` for `B5CheckV1`; SDK versions pinned in `gradle/libs.versions.toml`.
- **`S-A4` (Android O2 OCR & capture gate inputs):** **Resolved (Primary).** Bundled ML Kit (`16.0.1`) and `PdfRenderer` text APIs verified offline (`1.0` Select-row accuracy).

### 3.2 Resolved Runtime Configuration Constants

```json
{
  "reasoning_word_cap": 40,
  "l1_slot_release": "ON_SETTLE",
  "l1_deadline_ms": {
    "web": 20000,
    "android": 30000
  },
  "web_stage1_recommended_ceiling": 1806,
  "web_context_window": 9216,
  "android_output_caps": {
    "TriageFlatV1": 50,
    "VerdictFlatV1": 212,
    "VerdictFlatV1_cap30": 196,
    "B5CheckV1_text_json": 145,
    "O2PhysicalExtractFlatV1": 71
  },
  "android_pinned_versions": {
    "firebaseBom": "35.2.0",
    "firebaseAi": "18.2.0",
    "firebaseAiOndevice": "16.0.0-beta08",
    "firebaseAiKsp": "17.0.0",
    "mlkitTextRecognition": "16.0.1",
    "room": "2.8.5"
  },
  "pending_blaze_spikes": [
    "S-W6 (staging portion)",
    "S-W7 (IN_CLOUD portion)",
    "S-W9",
    "S-L2",
    "S-RP (cloud/Web/iOS portions)",
    "S-SC",
    "S-P2",
    "S-P3",
    "S-P4",
    "BE-1",
    "BE-2",
    "BE-3",
    "BE-4",
    "BE-5"
  ]
}
```

---

## 4. `PENDING_BLAZE` Gate & Phase 2 Engineering Follow-Ups

1. **`PENDING_BLAZE` Unblock Sequence:** Once GCP billing approves Blaze, execute `BE-1..BE-4`, `S-W6` staging CSP + `/rw` CORS (`toulmin-staging`), `S-W7` `PREFER_ON_DEVICE -> IN_CLOUD`, `S-W9` (`AltSourcesV1` + `googleSearch`), `S-L2` (`gemini-3.8-flash`), `S-SC` (spend caps + 4 gross-cost budgets + breakers + grounding SKU pricing), `S-RP` live replay checks, and `S-P2..S-P4` on iPhone 13 Pro Max (`BE-5` at Phase 2 entry).
2. **Manual Artifact & Pre-`R1-E` Local Follow-Ups (`S-N4`, `S-A1`/`S-A3`):**
   - Commit clean screenshots for `S-N4` (`07` §1.3 *Screenshots committed*): Web `chrome://on-device-internals` PNG and Android `adb shell screencap -p /sdcard/sn4.png && adb pull /sdcard/sn4.png` PNG (the existing local `sn4-xiaomi15tpro.png` was corrupted by PowerShell `>` UTF-16LE redirection and omitted from git).
   - Verify Xiaomi 15T Pro AICore `STABLE` weight download over Wi-Fi (`OnDeviceModelStatus.AVAILABLE`) before running Phase 1 `R1-E` `android_aicore_stable` (since `android_aicore_preview` is `B only` per `04` §6.1).
   - Optionally archive a clean-profile `downloadable` Web export log for `S-W1` `sw1-progress-shape` (`1800` numeric callbacks were observed live prior to Batch 1/2 cached exports).
3. **Phase 2 Client Resilience Notes Captured (Non-Blocking for Phase 0B):**
   - Web `L1` client (`apps/web`): proactively recycle `HybridModel` / Prompt API sessions well before ~200 accumulated calls / ~86 min in long-lived tabs (`S-W4` Batch 2 `kErrorUnknown` observation), and handle transient reload/semantic variance on first-time weight downloads (`S-W1` Batch 1 observation).
   - Android `L1` client (`apps/android`): AICore `PREVIEW` enforces burst rate limits (`[ErrorCode 9]` in `S-A3`); production/eval harnesses should pace sequential calls with bounded backoff while keeping `quotaBurst` unretried, and re-verify `STABLE` weight download once Xiaomi 15T Pro AICore delivers `STABLE` offline weights over unmetered Wi-Fi.
