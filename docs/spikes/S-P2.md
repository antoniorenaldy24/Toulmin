# Spike Record — `S-P2` (iOS Text-JSON Repair & Parse Rate)

- **Status:** `PENDING_BLAZE` (and pending physical Apple Developer / Xcode iPhone 13 Pro Max cloud-linked validation in this workspace environment)
- **Feature Flag:** `spike_s_p2_primary` = `false` (unresolved; pending real-device run)
- **Target Device / Hardware:** iPhone 13 Pro Max (`iOS 26.2`, `Firebase AI Logic`)
- **Owning Spec Sections:** `docs/spec/04_AI_RUNTIME_PROMPTS_AND_L3.md` §5.3, `docs/spec/07_EVAL_SPIKES_AND_ACCEPTANCE.md` §1.4

## Specification Criterion (`07` §1.4)

- Text-JSON parse rate on iPhone 13 Pro Max `>= 45/50` (`>= 90%`) valid JSON after at most one repair pass (`parse_ios_text_json`).
- **Pre-committed Fallback:** Show cloud result text and verdict only when text-JSON parsing fails beyond single-repair tolerance.

## Execution Status

- **Blocked Reason:** `PENDING_BLAZE` (Google Cloud Blaze billing activation pending support ticket review; iOS `IN_CLOUD` calls require cloud billing and live iOS Firebase project validation).
- No iOS metrics are fabricated. To be executed on iPhone 13 Pro Max once Blaze billing is active.
