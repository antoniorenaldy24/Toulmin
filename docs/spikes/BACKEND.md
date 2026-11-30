# Backend Spikes Record — `BE-1` through `BE-5` (`PENDING_BLAZE`)

- **Overall Status:** `PENDING_BLAZE` (Google Cloud Blaze billing activation is currently pending support ticket review)
- **Target Environment:** `toulmin-staging` (Firebase Cloud Functions 2nd gen, Firestore, Cloud Storage, Firebase Auth, Firebase App Check)
- **Owning Spec Sections:** `docs/spec/05_BACKEND_SECURITY_AND_FINOPS.md` (`VERIFY-AT-SPIKE` lines 304, 313, 318, 325, 363, 561, 653, 668) & `docs/spec/07_EVAL_SPIKES_AND_ACCEPTANCE.md` §1.5

> **Integrity Notice:** No cloud deployment, staging endpoint call, or external bibliographic API staging probe has been executed yet while Blaze billing activation is pending. No metrics are fabricated below.

---

## Spike Matrix (`07` §1.5)

| Spike | Owner Spec Anchor | Verification Scope | Current Status | Pre-committed Deterministic Fallback (`07` §1.5) |
|---|---|---|---|---|
| **`BE-1`** | `05`, `07` §1.5 | Client-IP derivation (`X-Forwarded-For` rightmost entry added by Google Front End) tested with forged headers (1/2/5 entries; private/public); constant right index implemented in `functions/src/common/clientIp.ts` (`10/10` forged cases) | **`PENDING_BLAZE`** | Index cannot be determined -> per-network limits are disabled; per-UID and global limits stay; the anonymous L2 global limit is lowered to `20` per day and the README states it |
| **`BE-2`** | `05` (lines 304, 313, 318, 363, 561), `07` §1.5 | Live bibliographic & licence sources: `(a)` OpenAlex OR-filter limit & key pricing; `(b)` Crossref polite-pool limits & retraction fields (`relation`, `updated-by`); `(c)` Retraction Watch CSV format via Crossref; `(d)` Europe PMC (`<license>`) & Unpaywall (`best_oa_location.license`) on `20` DOIs (`>= 19/20`); `(e)` arXiv OAI-PMH `GetRecord` (`https://oaipmh.arxiv.org/oai`, `metadataPrefix=arXivRaw`, `<license>`) on `20/20` arXiv IDs through `/global/arxivLock` (`3 s` spacing) | **`PENDING_BLAZE`** | `(a)` singleton `GET /works/doi:{doi}`; `(b)` default rates of `05` + Retraction Watch snapshot + OpenAlex `is_retracted`; `(c)` OpenAlex `is_retracted` + Crossref relations only; `(d)` sources without a reliable licence field are never cached in `/refmeta`; `(e)` arXiv full text is fetched for the request but **never cached server-side** |
| **`BE-3`** | `05`, `07` §1.5 | `(a)` App Check enforcement for Firebase Authentication (`Preview`) in production (`5/5` scripted sign-ups rejected; real Web client accepted); `(b)` `request.app.alreadyConsumed === true` on `quotaGuard` & `redeemJudgeCode` rejecting replay with `REPLAYED_TOKEN` | **`PENDING_BLAZE`** | `(a)` enforcement breaks a real client -> turn it off, keep the Authentication sign-up rate limit at its lowest setting, lower the anonymous L2 pool to `5` per UID, `10` per network and `20` global per day, and record the residual risk in the README & operator runbook; `(b)` flag absent -> client sends a random 128-bit nonce and the function stores `sha256hex(nonce)` at `/global/nonces/{hash}` (`expireAt = now + 10 min`), rejecting repeated nonces |
| **`BE-4`** | `05` §3.0–§3.1 (`line 325`), `07` §1.5, `AC-SEC-11`, `AC-SEC-12` | `(a)` Private `oaParse` / `oaParseJudge` IAM with **`invoker = oafetch-sa` ONLY** (`403` on unauthenticated `curl`, end-user ID token, and non-`oafetch-sa` service account; `oaparse-sa` has zero project IAM roles & zero secret access; CI fails on outbound HTTP from parser; `12` concurrent `oaFetch` requests queue without `429`); `(b)` `GET https://doi.org/api/handles/{doi}` (`responseCode` `1`/`200` -> registered, `100` -> `DOI_NOT_FOUND`) | **`PENDING_BLAZE`** | `(a)` any check fails -> `oaParse` is not deployed (`oaFetch` serves metadata & abstracts only and README states open-access full text is unavailable); `(b)` `HEAD https://doi.org/{doi}` without following redirects (`404 -> DOI_NOT_FOUND`, `301/302/303 -> registered`) |
| **`BE-5`** | `05` §4.3.2, `07` §1.5, `AC-SEC-14` | **Phase 2 check:** Direct VPC Egress for `oaParse` / `oaParseJudge` on `toulmin-staging` (no Serverless VPC Access connector, no always-on instance, no reserved static address) with deny-all egress firewall at zero fixed cost | **`PENDING_BLAZE`** | Any fixed charge or unavailable -> keep default egress; parser stays isolated by `oaparse-sa` (zero roles, zero secrets), absence of HTTP clients in code, and `pdfjs-dist >= 4.2.67` (`isEvalSupported: false`); README & `SECURITY.md` describe it as **"separated from credentials"**, never as network-isolated; **a Serverless VPC Access connector is never provisioned** |

---

## Blaze Activation Resume Checklist

Once Google Cloud billing support activates Blaze on `toulmin-staging`:
1. Deploy staging functions (`oaParse`, `oaParseJudge`, `oaFetch`, `oaFetchJudge`, `quotaGuard`, `redeemJudgeCode`, `budgetBreaker`, `recaptchaBreaker`, `cspReportStaging`) with per-class least-privilege service accounts (`oaparse-sa`, `oafetch-sa`, etc.).
2. Execute `BE-1` through `BE-4` probes in `toulmin-staging`, capture raw request/response logs and latencies, and update this file and `docs/spikes/RESOLUTION.md`.
3. Execute `S-W6` staging preview CSP report test + `/rw` CORS check on `toulmin-staging`, `S-W7` `PREFER_ON_DEVICE -> IN_CLOUD` consent check, `S-W9` `PREFER_IN_CLOUD` (`AltSourcesV1` + `googleSearch`), `S-L2` `gemini-3.8-flash` L2 adjudication & cost benchmark, `S-SC` spend caps (`AI Logic US$60`, `Cloud Functions US$40`) + 4 gross-cost budgets (`gross`, `ai-logic`, `uncapped`, `recaptcha`) + `budgetBreaker` / `recaptchaBreaker` + grounding SKU pricing, `S-RP` live App Check replay protection & Auth enforcement check, and `S-P2..S-P4` iOS checks.
4. Execute `BE-5` at Phase 2 entry (before `oaParse` is deployed).
