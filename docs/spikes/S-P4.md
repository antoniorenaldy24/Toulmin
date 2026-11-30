# Spike Record — `S-P4` (iOS App Check: App Attest & DeviceCheck Fallback)

- **Status:** `PENDING_BLAZE`
- **Feature Flag:** `spike_s_p4_primary` = `false` (unresolved; pending real-device staging check)
- **Target Device / Hardware:** iPhone 13 Pro Max (`iOS 26.2`, `AppAttestProvider` / `DeviceCheckProvider`)
- **Owning Spec Sections:** `docs/spec/07_EVAL_SPIKES_AND_ACCEPTANCE.md` §1.4, `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md` §7

## Specification Criterion (`07` §1.4)

- Confirm App Attest works against staging endpoints with automatic DeviceCheck fallback on iPhone 13 Pro Max (`iOS 26.2`), enforcing production replay protection without debug providers.
- **Pre-committed Fallback:** DeviceCheck provider fallback with `AC-*` parity tracking in staging prior to release.

## Execution Status

- **Blocked Reason:** `PENDING_BLAZE` (Requires deployed staging Cloud Functions / Firebase project under Blaze plan).
- No iOS metrics are fabricated.
