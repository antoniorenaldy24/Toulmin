# Spike Record — `S-P3` (iOS `HybridModel` Availability & Cloud Fallback)

- **Status:** `PENDING_BLAZE`
- **Feature Flag:** `spike_s_p3_primary` = `false` (unresolved; pending real-device run)
- **Target Device / Hardware:** iPhone 13 Pro Max (`iOS 26.2`)
- **Owning Spec Sections:** `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md` §5.3 (`VERIFY-AT-SPIKE` line 1480), `docs/spec/07_EVAL_SPIKES_AND_ACCEPTANCE.md` §1.4

## Specification Criterion (`07` §1.4 & `04` §5.3)

- iPhone 13 Pro Max `HybridModel` (`PREFER_ON_DEVICE`) fallback must complete `10/10` calls `IN_CLOUD` cleanly without crashes or unsupported readiness hangs, recording exact `modelVersion` strings returned by the iOS Firebase AI Logic SDK.
- **Pre-committed Fallback:** Call the secondary cloud model directly whenever on-device readiness / `HybridModel` path is unavailable on older iPhones.

## Execution Status

- **Blocked Reason:** `PENDING_BLAZE` (Google Cloud Blaze billing activation pending support ticket review; iPhone 13 Pro Max `IN_CLOUD` execution requires active Firebase Blaze backend).
- No iOS metrics are fabricated.
