---
changeKind: fix
packages:
  - "@typespec/http-client-java"
---

Preserve existing generated SDK files when postprocessing fails, reject conflicting output paths, and avoid replacing files whose contents have not changed.
