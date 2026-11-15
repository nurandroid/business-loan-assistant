# lossless-json

- Runtime dependency: lossless-json **4.3.3**, UMD browser distribution (unmodified).
- Upstream: https://github.com/josdejong/lossless-json
- Published source: https://unpkg.com/lossless-json@4.3.3/lib/umd/lossless-json.js
- SHA-256: `ff89cdbb0182046faeca33e210c86a07e593a6c36c857cc56d99c634ae839132`
- License: MIT, copied verbatim in `LICENSE-lossless-json.md` from
  https://unpkg.com/lossless-json@4.3.3/LICENSE.md
- No CDN requests at runtime, npm build, or separate installation required.
- Git attributes pin LF for browser assets, preserving this digest on Windows checkouts.

All HTTP JSON is read as text and parsed by this library. Decimal inputs become
LosslessNumber and are serialized as JSON numbers. Only bounded known integer
fields explicitly pass through Number. The application never calculates payments.
