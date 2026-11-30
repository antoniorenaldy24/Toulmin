# S-W7 — No-Qualifying-Hardware `NO_LOCAL_MODEL` Behavior

- **Execution Mode:** `LIVE_BROWSER` *(local Spark `NO_LOCAL_MODEL` portion)* / **`PENDING_BLAZE`** *(`PREFER_ON_DEVICE -> IN_CLOUD` fallback portion)*
- **Outcome:** **PENDING_BLAZE** *(Local Spark portion **PASS**; cloud `PREFER_ON_DEVICE -> IN_CLOUD` portion blocked on Google Cloud Blaze billing activation)*
- **Feature Flag:** `spike_s_w7_primary = false`
- **Target Record:** `/docs/spikes/S-W7.md`
- **Pass Criterion:** `checkEnvironment()` reason shown; Confidential sends `0` AI Logic requests; Standard consent class A uses `PREFER_ON_DEVICE` and returns `inferenceSource === "IN_CLOUD"` (`07` §1.2).
- **Fallback Action:** If target laptop unexpectedly has a local model, test in a Chrome profile with the on-device model component disabled/deleted and document in README.

## Hardware Substitution Note (Transparency)

The original target Lenovo ThinkPad experienced a hardware failure during Phase 0B. Per `07` §1.2 fallback procedure, the local `NO_LOCAL_MODEL` behavior was verified on Windows using an isolated Chrome `158` profile (`--user-data-dir`) with `#prompt-api = Disabled`:
- `checkEnvironment()` returned `readiness = "unsupported"`, `envReasons = ["API_MISSING"]`, and exact UI reason copy `"This Chrome build does not offer the built-in model."` (`04` §5.1.2).
- `0` outbound AI Logic requests (`ON_DEVICE = 0`, `IN_CLOUD = 0`, `NONE = 0`).
- `PREFER_ON_DEVICE -> IN_CLOUD` execution after consent class A requires Blaze billing and `VITE_RECAPTCHA_ENTERPRISE_SITE_KEY` and is marked **`PENDING_BLAZE`**.

## Environment (Local Spark Profile)

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (isolated `--user-data-dir`, `#prompt-api = Disabled`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=unsupported`, `envReasons=["API_MISSING"]`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T22:01:04.639Z`
- **Duration (ms):** `1187`

## Measurements

| Metric | Value |
|---|---|
| `readiness` | `unsupported` |
| `envReasons` | `["API_MISSING"]` |
| `reasonCopy` | `This Chrome build does not offer the built-in model.` |
| `preferOnDeviceInferenceSource` | `NONE` *(pending Blaze cloud billing)* |
| `validJson` | `false` *(pending Blaze cloud billing)* |

## Remaining `PENDING_BLAZE` Checklist

- [ ] **sw7-prefer-on-device-cloud:** Repeat Standard mode consent class A flow with Blaze active and verify `PREFER_ON_DEVICE` returns `inferenceSource === "IN_CLOUD"` (`PENDING_BLAZE`).

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W7` | `00 §6.1`, `04 §5.1.2`, `07 §1.2` | `PENDING_BLAZE` (Local isolated Chrome 158 `#prompt-api=Disabled` verified `unsupported`/`API_MISSING`/reason copy/`0` cloud calls after ThinkPad hardware failure; `PREFER_ON_DEVICE -> IN_CLOUD` pending Blaze) | `/docs/spikes/S-W7.md` (`LIVE_BROWSER` + `PENDING_BLAZE`) |
