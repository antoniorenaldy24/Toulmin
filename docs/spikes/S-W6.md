# S-W6 — Production CSP, Trusted Types, Grounding Blob Iframe & Staging Reporting

- **Execution Mode:** `LIVE_BROWSER` *(local preview portion)* / **`PENDING_BLAZE`** *(staging preview reporting & live App Check)*
- **Outcome:** **PENDING_BLAZE** *(Local `vite preview` client checks `3/3` **PASS**; staging preview deployment on `toulmin-staging` with `cspReportStaging`, live reCAPTCHA Enterprise App Check, callable hosts, and `/rw` Storage bucket CORS blocked on Google Cloud Blaze billing activation)*
- **Feature Flag:** `spike_s_w6_primary = false` *(default fallback rule active until staging preview verification completes)*
- **Target Record:** `/docs/spikes/S-W6.md`
- **Pass Criterion:** Zero CSP or Trusted Types violations across `3` full runs on `toulmin-staging` preview channel with `; report-to csp` -> `cspReportStaging` and `0` console violations on production (`07` §1.2).
- **Fallback Action:** Add only the exact host, path, or Trusted Types policy name reported in the violation report; never add `'unsafe-inline'`, `'unsafe-eval'`, or wildcard hosts (`05` §2.4).

## Environment (Local `vite preview` Portion)

- **Platform / UA:** `Win32` | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36` (Chrome `158.0.8127.89`, build commit `7e05057`)
- **Chrome / Readiness:** `chromeMajor=158`, `readiness=available`
- **SDKs / Libraries:** `firebase` `>=12.14.0` (`^12.14.0`), `pdfjs-dist` `4.10.38`, `dompurify` `3.5.0`
- **Recorded At:** `2026-11-28T19:51:13.513Z`
- **Duration (ms):** `156`

## Local Client Measurements (`vite preview`, `3/3` PASS)

| Metric | Value |
|---|---|
| `trustedTypesHostApi` | `true` |
| `checksPassed` | `3` |
| `checksTotal` | `3` |
| `externalScriptsCount` | `1` |
| `srcdocCount` | `0` |
| `blobIframeCreated` | `true` |

```json
[
  { "name": "trusted_types_rules", "ok": true, "detail": "recaptchaOK=true, dotSeg=true, domAvailable=true, domPurifySafe=true" },
  { "name": "no_srcdoc_and_external_script_check", "ok": true, "detail": "externalScripts=1, unexpectedScripts=0, srcdoc=0" },
  { "name": "blob_grounding_iframe", "ok": true, "detail": "blob=true, sandbox=\"allow-popups allow-popups-to-escape-sandbox\", srcdocMutated=false" }
]
```

## Remaining `PENDING_BLAZE` Checklist

- [ ] **sw6-staging-preview:** Deploy preview channel to `toulmin-staging` with `; report-to csp` and `Reporting-Endpoints` pointing to `cspReportStaging` (`PENDING_BLAZE`).
- [ ] **sw6-recaptcha-policies:** Load live reCAPTCHA Enterprise App Check on staging & production DevTools and record any Trusted Types policy names created (`PENDING_BLAZE`).
- [ ] **sw6-workers-and-rw:** Verify Vite module workers, `pdfjs` worker via `toulmin-worker`, callable hosts, Storage hosts, and `/rw` snapshot download with bucket CORS (`PENDING_BLAZE`).

## Marker Resolution Preview

| Spike ID | Marker Locations | Outcome | Source |
|---|---|---|---|
| `S-W6` | `05 §2.4`, `07 §1.2` | `PENDING_BLAZE` (Local `vite preview` client checks `3/3` PASS; `toulmin-staging` preview channel, `cspReportStaging`, live reCAPTCHA Enterprise, and `/rw` bucket CORS pending Blaze activation) | `/docs/spikes/S-W6.md` (`LIVE_BROWSER` + `PENDING_BLAZE`) |
