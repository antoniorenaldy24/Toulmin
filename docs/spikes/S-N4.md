# S-N4 — Model Generation & Version Capture (Web + Android)

- **Execution Mode:** `LIVE_BROWSER` + `LIVE_ANDROID_DEVICE`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_n4_primary = true`
- **Target Record:** `/docs/spikes/S-N4.md`
- **Pass Criterion:** Record model name, Chrome version, and component version from `chrome://on-device-internals` (PC Ryzen 7) and `getBaseModelName()` + AICore `versionCode` (Xiaomi 15T Pro) (`07` §1.3).
- **Fallback Action:** Record AICore/Chrome version from system settings and state model generation per Google's device table / "model generation not readable on this device".
- **Marker Locations:** `00 §6.1`, `04 §5.2.1`, `06 §3.4`, `07 §1.3`

---

## 1. Web (Windows PC Ryzen 7, Chrome 158)

- **Execution Mode:** `LIVE_BROWSER`
- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, build commit `7e05057` on `vite preview`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T19:51:13.521Z`
- **Duration (ms):** `4`

| Metric | Value |
|---|---|
| `chromeMajor` | `158` |
| `platform` | `Win32` |
| `readiness` | `available` |
| `internalsModelName` | `nano_v3_gpu_component` |
| `internalsComponentVersion` | `2025.8.8.1141` |
| `notes` | `null` |

- [x] **sn4-chrome-internals-capture:** Opened `chrome://on-device-internals` on Windows PC Ryzen 7 and recorded `nano_v3_gpu_component` (`2025.8.8.1141`).
- [ ] **sn4-chrome-internals-screenshot:** Commit `chrome://on-device-internals` PNG screenshot before the Phase 0/Phase 3 screenshot gate (`07` §1.3 *Screenshots committed*).
- *(MacBook M5 is informative-only per `07` profile table and was not executed in this Phase 0B batch.)*

---

## 2. Android (Xiaomi 15T Pro, Dimensity 9400+)

- **Execution Mode:** `LIVE_ANDROID_DEVICE`
- **Device / SoC:** `Xiaomi 2506BPN68G` (SoC: `MT6991` / Dimensity 9400+)
- **Android OS:** Android `16` (SDK `36`), `Airplane Mode=false`
- **AICore / Model:** `installed=true`, `versionName=26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`, `versionCode=545582`, `baseModelName=nano-v4-fast`
- **Firebase Config:** `hasGoogleServicesJson=true`, `firebaseAppInitialized=true`
- **Pinned SDKs:** `firebaseBom=35.2.0`, `firebaseAi=18.2.0`, `firebaseAiOndevice=16.0.0-beta08`, `firebaseAiKsp=17.0.0`, `mlkitTextRecognition=16.0.1`, `room=2.8.5`
- **Recorded At:** `2026-11-28T14:43:27.250Z`
- **Duration (ms):** `10`

| Metric | Value |
|---|---|
| `aicoreInstalled` | `true` |
| `aicoreVersionCode` | `545582` |
| `aicoreVersionName` | `26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11` |
| `baseModelName` | `nano-v4-fast` |
| `baseModelReadable` | `true` |
| `socModel` | `MT6991` |
| `deviceModel` | `Xiaomi 2506BPN68G` |

```json
[
  {
    "baseModelName": "nano-v4-fast",
    "aicoreVersionCode": 545582,
    "errorClass": "none",
    "errorMessage": "none"
  }
]
```

### Manual Checklist Note

- [ ] **sn4-screenshot-android:** Capture clean binary PNG screenshot via `adb shell screencap -p /sdcard/sn4.png && adb pull` before Phase 0/Phase 3 screenshot gate (`07` §1.3 *Screenshots committed*; the initial `sn4-xiaomi15tpro.png` capture via PowerShell `adb exec-out ... >` was corrupted by Windows UTF-16LE redirection and omitted from git).
