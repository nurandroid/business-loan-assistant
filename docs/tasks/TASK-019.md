# TASK-019 — Entrepreneur and manager web interface

Base: `7efeb4a326233d20ebf01c3fb92f22ee49a01cd9`.
Branch: `task/019-web-interface`. Local implementation for independent review.

## Scope and user flow

Russian same-origin static UI: create/open/local history; seven-field edit with
version/no-op awareness; attempt selection and full dialogue; separate answer saving
and AI processing; four ordinary editable facts with states/periods/evidence; explicit
immutable confirmation; explicit analysis and full saved report/schedule history;
manager filters, immutable materials, TAKE/CLOSE and action history. Hash routes
survive refresh. Educational roles provide no authentication. No public deployment.

Only new endpoint: GET /api/ui/config `{aiMode: DEMO|REAL}`, from loan.ai.mode,
strict OpenAPI with DEMO/REAL HTTP captures. No provider/recovery/DB writes/secrets.
Existing APIs, migrations, budgets, arithmetic and invariants are unchanged.

The [exact walkthrough](../demo-web.md) links the existing dialog fixtures to a
single appended `task019-dialogue-edited` analysis fixture. The production DEMO
adapters and server validators remain in use. Unsupported prepared input stays a
technical failure, not an invented negative recommendation.

## Modules and correctness

- `api.js`: text-based lossless JSON; decimal text → exact JSON numbers.
- `commands.js`: durable request snapshot and explicit same-key/body replay.
- `drafts.js`: browser-known IDs and session form convenience.
- `entrepreneur.js`: applications, attempts, review/confirmation and analysis.
- `manager.js`: queue filters, immutable materials and stateful actions.
- `view.js`: safe DOM, Russian labels and exact display, full saved plan.
- `app.js`: explicit screen generation, role/hash navigation, mode and recovery UI.

Every mutation is saved before sending. Storage failure blocks sending. Unknown
network results survive refresh; repeated presses cannot start a parallel command.
202 retains operation linkage; bounded GET polling and explicit checks do not
recover operations. Only an explicit original POST replay can do so. There is no
offline queue, service worker, background mutation or automatic mutation retry.
Terminal replay rereads live state. Form conflicts preserve text and require
deliberate expectation acknowledgement, without automatically resubmitting.

Facts retain UNKNOWN/NONE/KNOWN/CONFLICT distinctions. Original evidence objects
are selected rather than fabricated; only the server creates USER_EDIT. Original
answers are never trimmed by the client. The fifth accepted answer must be processed
before confirmation, and no sixth question is offered. Historical facts/reports
remain readable while new historical manager actions are unavailable.

## Dependencies and verification

Runtime: vendored lossless-json 4.3.3, MIT, browser UMD/hash/license in static/vendor.
Test scope: Selenium Java 4.27.0, Testcontainers Selenium/PostgreSQL/JUnit 1.21.4;
browser `selenium/standalone-chrome:4.27.0-20241204`. No npm/build pipeline or separate
user installation. Existing Docker/Maven obtain test artifacts.

Required independent runs:

1. `tools/verify.ps1`: clean Maven backend/HTTP suite, fresh captures, Docker
   OpenAPI validation and all existing self-tests; no browser execution.
2. `mvnw.cmd -B -Pui-e2e verify`: actual Selenium Docker browser suite against real
   PostgreSQL and HTTP application. CI runs the same in a separate ui-e2e job.

Browser scenarios cover the full prepared flow through CLOSE, refresh/selection,
lost committed create and TAKE responses with exact replay, kopecks and large exact
candidate numbers, fifth-answer failure/retry, technical FAILED vs verdict, all three
verdicts, historical materials, draft/manager conflict input retention, no-op versions,
fieldErrors, HTML-like text, storage failure, unknown mode and stale GET navigation.
The RUNNING replay scenario verifies an actual 202, durable operation linkage,
bounded GET observation and one provider invocation without automatic POST retries.
All AI scenarios are DEMO or explicit test providers, with no paid OpenAI calls.

Actual commands/counts/outcomes, manual visual observations, limitations and the
verified Git tree are recorded in the external verification-report.md. handoff.md
contains full BASE/HEAD and paths; Antigravity reviewer is not launched automatically.
No merge/push before independent review and acceptance. tools/package-review.ps1
and its secret filter are unchanged.
