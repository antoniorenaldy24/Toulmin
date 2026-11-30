# S-W9 — Web `PREFER_IN_CLOUD` *Find Alternative Sources* (`AltSourcesV1`)

- **Execution Mode:** `PENDING_BLAZE`
- **Outcome:** **PENDING_BLAZE**
- **Feature Flag:** `spike_s_w9_primary = false` *(remains at conservative fallback default until Blaze execution)*
- **Target Record:** `/docs/spikes/S-W9.md`
- **Pass Criterion:** Online `10/10` `IN_CLOUD` with valid `AltSourcesV1` JSON (`tools: [{ googleSearch: {} }]`); offline `10/10` `ON_DEVICE` with valid JSON (`07` §1.2).
- **Fallback Action:** Online uses `ONLY_IN_CLOUD` with search; offline uses `ONLY_ON_DEVICE` library ranking; README describes the feature as two modes (`04` §4.5).
- **Marker Locations:** `04 §4.5`, `07 §1.2`

## Status & Blocking Dependency

Not executed in Phase 0B local batch because `PREFER_IN_CLOUD` online calls require Firebase AI Logic cloud billing (Google Cloud Blaze activation currently pending support ticket review).
