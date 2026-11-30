# S-SC — Service Spend Caps, Cloud Billing Budgets & Breakers

- **Execution Mode:** `PENDING_BLAZE`
- **Outcome:** **PENDING_BLAZE**
- **Feature Flag:** `spike_s_sc_primary = false` *(remains at conservative fallback until Blaze execution)*
- **Target Record:** `/docs/spikes/S-SC.md`
- **Pass Criterion:** Service spend caps (AI Logic US$60, Cloud Functions US$40) and 4 gross-cost budgets (`gross`, `ai-logic`, `uncapped`, `recaptcha`) configured; Pub/Sub alerts trigger `budgetBreaker` / `recaptchaBreaker` within SLAs; cap behaviour and grounding SKU price recorded (`07` §1.3).
- **Fallback Action:** Rely on breakers and pools if a service cap is unavailable; compute `ratio = costAmount / budgetAmount` if payload fields differ; assume US$14 / 1,000 grounding queries with no free allowance (`05` §4.2, §6).
- **Marker Locations:** `05 §4.2`, `07 §1.3`, `07 §1.7`

## Status & Blocking Dependency

Not executed in Phase 0B local batch because GCP service-level spend caps, Billing Budgets, and Pub/Sub Cloud Function breakers require Google Cloud Blaze billing activation (currently pending support ticket review).
