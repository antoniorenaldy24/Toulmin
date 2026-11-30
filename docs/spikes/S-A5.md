# S-A5 — Android bundledSample Zero-Network Contract & Room @Fts4

- **Execution Mode:** `LIVE_ANDROID_DEVICE`
- **Outcome:** **PASS**
- **Feature Flag:** `spike_s_a5_primary = true`
- **Target Record:** `/docs/spikes/S-A5.md`
- **Summary:** Verified in both **Airplane Mode** (`2026-11-28T14:55:59.108Z`) and **Wi-Fi ON** (`2026-11-28T14:59:48.832Z`): `resolvedTier=PREVIEW`, `coreL0SsotOk=true`, `forbiddenNetworkClassCount=0`, `debugClassCount=0`, `fts4=20/20` (`BundledSQLiteDriver`), `l1OnDeviceSuccess=true`, `uidTxDeltaBytes=0`, `uidRxDeltaBytes=0`, corroborated by `adb shell dumpsys netstats` (`uid=10331`).
- **Pass Criterion:** `ONLY_ON_DEVICE` call succeeds offline without App Check/Auth; zero outbound network bytes/classes in Airplane Mode and Wi-Fi ON; Room `@Fts4` returns `20/20` query matches (`07` §1.4).
- **Fallback Action:** Any outbound connection is a blocking defect; FTS4 failure falls back to BM25 over plain Room table in memory.

## Environment

- **Device / SoC:** `Xiaomi 2506BPN68G` (SoC: `MT6991`)
- **Android OS:** Android `16` (SDK `36`)
- **AICore / Model:** `installed=true`, `versionName=26.10.15.11.release.mediatek.prod_aicore_20261015.00_RC11`, `versionCode=545582`, `baseModelName=n/a` (`nano-v4-fast` per `S-N4`)
- **Firebase Config:** `hasGoogleServicesJson=true`, `firebaseAppInitialized=true`
- **Pinned SDKs:** `firebaseBom=35.2.0`, `firebaseAi=18.2.0`, `firebaseAiOndevice=16.0.0-beta08`, `firebaseAiKsp=17.0.0`, `mlkitTextRecognition=16.0.1`, `room=2.8.5`

## Measurements (Airplane Mode & Wi-Fi ON)

| Metric | Airplane Mode (`14:55:59Z`) | Wi-Fi ON (`14:59:48Z`) |
|---|---|---|
| `resolvedTier` | `PREVIEW` | `PREVIEW` |
| `previewStatus` | `AVAILABLE` | `AVAILABLE` |
| `stableStatus` | `DOWNLOADABLE` | `DOWNLOADABLE` |
| `coreL0SsotOk` | `true` | `true` |
| `promptCountVerified` | `5` | `5` |
| `forbiddenNetworkClassCount` | `0` | `0` |
| `debugClassCount` | `0` | `0` |
| `fts4Driver` | `BundledSQLiteDriver` | `BundledSQLiteDriver` |
| `fts4Matched` | `20` | `20` |
| `fts4Total` | `20` | `20` |
| `l1OnDeviceSuccess` | `true` | `true` |
| `uidTxDeltaBytes` | `0` | `0` |
| `uidRxDeltaBytes` | `0` | `0` |
| `durationMs` | `4075` | `4133` |

## `adb shell dumpsys netstats` Proof (`uid=10331`, Wi-Fi ON)

Before (`netstats-before.txt`) and after (`netstats-after.txt`) running `S-A5` with Wi-Fi enabled (`wifiNetworkKey="CCC"wpa2-psk`, `uid=10331`):

- `set=DEFAULT` (`st=1795874400`): `rb=52 rp=1 tb=52 tp=1` → `rb=52 rp=1 tb=52 tp=1` (**0 bytes / 0 packets delta**)
- `set=FOREGROUND` (`st=1795867200`): `rb=4981 rp=12 tb=2210 tp=14` → identical (**0 delta**)
- `set=FOREGROUND` (`st=1795874400`): `rb=10031 rp=20 tb=4110 tp=23` → identical (**0 delta**)

## Manual Verification Checklist

- [x] **sa5-netstats-airplane-and-wifi:** Verified `uidTxDeltaBytes=0` / `uidRxDeltaBytes=0` in both Airplane Mode and Wi-Fi ON (`dumpsys netstats` invariant for `uid=10331`).
- [ ] **sa5-pcapdroid-release-apk:** Capture full PCAPdroid session on the final Phase 2 release `bundledSample` APK (O1–O4 + local file import) once Pocket Ledger UI is complete (`07` §1.4).

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-A5` | `00 §5 D-18`, `04 §5.2.3`, `06 §3.1`, `06 §3.2`, `07 §1.4` | PASS (primary `spike_s_a5_primary = true`) | `/docs/spikes/S-A5.md` (`LIVE_ANDROID_DEVICE`) |

## Raw Samples (JSON)

```json
[
  {
    "resolvedTier": "PREVIEW",
    "forbiddenNetworkClasses": "",
    "debugClasses": "",
    "ftsError": "none",
    "l1Error": "none",
    "coreL0Detail": "normLen=33, tokens=5, prompts=5"
  }
]
```
