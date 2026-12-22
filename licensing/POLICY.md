# PraiseView Church License Policy

## Agreed product rules

- One lifetime license code is issued per parish.
- A new parish license allows five active installations by default.
- The installation allowance is configurable per parish and may be increased without issuing a new license code.
- There are no renewals or scheduled expirations.
- Each installation checks in online every 30 days.
- A previously valid signed receipt remains usable for a 30-day offline grace period after its next-check date. During grace, PraiseView warns the operator and keeps licensed features available. After grace, only licensed features are disabled; core projection remains available.
- Browser Video Projection and future streaming capabilities require a currently valid license or a receipt within grace.
- Parish-owned Songs and Prayers synchronize weekly among that parish's licensed installations.
- Installation slots are explicit records, not hardware fingerprints. A parish administrator can release a replaced computer's slot.

## Operational decisions for Phase 2

- License records live in a **private** GitHub repository, separate from this public application repository.
- Store only a cryptographic hash of each high-entropy license code, never the plaintext code.
- Store the Worker signing private key and GitHub App credentials as Cloudflare Worker secrets. PraiseView will later embed only the corresponding public verification key.
- Keep installation allocation and library data in Cloudflare D1; GitHub remains the editable source of parish/license policy.
- Each parish has one D1 tenant record and library rows are keyed by parish ID. This avoids one database per parish and makes access isolation enforceable in queries.
- Failed or unavailable online checks do not invalidate a still-within-grace receipt.

## Deployment ownership

The app owner must create the private GitHub registry and Cloudflare account, then provide the registry repository coordinates and configure secrets. No live credentials belong in this repository. Deployment is a separate operational step after local validation.
