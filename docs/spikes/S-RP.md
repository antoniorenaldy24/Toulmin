# S-RP — Replay Protection (`useLimitedUseAppCheckTokens`), App Check for Auth & Android Boundary

- **Execution Mode:** `LIVE_ANDROID_DEVICE` *(Android `bundledSample` boundary)* / **`PENDING_BLAZE`** *(Web & iOS cloud replay protection)*
- **Outcome:** **PENDING_BLAZE** *(Android `bundledSample` offline boundary **PASS**; Web & iOS live cloud limited-use App Check token verification pending Blaze billing activation)*
- **Feature Flag:** `spike_s_rp_primary = false` *(Android `bundledSample` boundary verified `true`; cloud `S-RP` verification pending Blaze)*
- **Target Record:** `/docs/spikes/S-RP.md`
- **Pass Criterion:** (1) `>= 19/20` success per platform with `useLimitedUseAppCheckTokens: true`; (2) captured token replay rejected; (3) reCAPTCHA Enterprise assessments recorded; (4) `10/10` scripted anonymous sign-ups rejected and `10/10` real sign-ups accepted; (5) Authenticated-users mode confirmed; (6) large-request limit recorded (`07` §1.3).
- **Fallback Action:** Keep replay protection enforced (D-18); disable cloud features on any failing platform; lower anonymous L2 pool per `07` §1.3 if enforcement or replay fails.

## 1. Android `bundledSample` Boundary Verification (`PASS`)

- **Device / SoC:** `Xiaomi 2506BPN68G` (SoC: `MT6991`), Android `16` (SDK `36`)
- **Recorded At:** `2026-11-28T14:46:54.142Z`
- **Summary:** Firebase BoM `35.2.0` (`>= 34.14.0: true`); `bundledSample` omits `firebase-appcheck*`, `Play Integrity`, and debug providers (`appCheckCorePresent=false`, `debugClassesCount=0`) and makes zero cloud AI Logic calls (`04` §5.2.3, `05` §4.3.1).

| Metric | Value |
|---|---|
| `firebaseBomPinned` | `35.2.0` |
| `bomMeetsMinimum34_14_0` | `true` |
| `appCheckCorePresent` | `false` |
| `debugClassesCount` | `0` |

## 2. Web & iOS Cloud Replay Protection (`PENDING_BLAZE`)

- [ ] **srp-web-ios-limited-use:** Run `20` cloud calls on Web (`firebase >= 12.14.0`) and iOS (`firebase-ios-sdk >= 12.2.0`) with `useLimitedUseAppCheckTokens: true` (`PENDING_BLAZE`).
- [ ] **srp-replay-curl:** Capture one limited-use token and confirm replay rejection (`PENDING_BLAZE`).
- [ ] **srp-auth-app-check:** Verify App Check for Firebase Authentication (Preview) (`10/10` unattested sign-ups rejected, `10/10` Web sign-ups accepted) and large-request test in staging (`PENDING_BLAZE`).

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-RP` | `00 §6.2`, `04 §5.2.3`, `05 §4.3.1`, `05 §5.1`, `07 §1.3`, `07 §1.7` | Android `bundledSample` boundary PASS (`BoM 35.2.0`); Web/iOS cloud replay protection, App Check for Auth, and large-request check `PENDING_BLAZE` | `/docs/spikes/S-RP.md` (`LIVE_ANDROID_DEVICE` + `PENDING_BLAZE`) |
