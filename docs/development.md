# Development

## AI-assisted engineering process — adopted 2026-11-19

Use the existing owner -> acting architect -> executor -> independent read-only
review -> architect/owner acceptance workflow. No extra coordinator or orchestration
platform is required. English technical assignments/reviews, Russian owner summaries
with a short plain-language explanation. [AGENTS](../AGENTS.md) provides entry links;
[project status](project-status.md) identifies the active task and next allowed action.

Before implementation, state the result, scope/exclusions, affected components and
contracts, complexity (S/M/L), risk (low/medium/high), acceptance criteria and needed
checks. Consider a simpler existing solution first. Complexity and risk are separate:
a small financial/authorization/prompt change can still require high-risk review.
Use Test First when useful; do not add mirror tests or procedures without a concrete
failure mode. Routine implementation choices within accepted scope need no repeated
owner approval; material scope/risk/process changes do.

Record actual commands, results and gaps against the final changes. For uncommitted
work, identify base SHA plus changed-file hashes or equivalent reviewed-tree evidence;
SHA alone does not identify a mutable working tree. Keep detailed evidence external
and concise outcome/references in status/TASK. Distinguish structural/DB/HTTP tests,
static review and live model semantics: one does not prove the others. Independent
reviewers report which checks they actually reproduced. Acceptance, publication,
CI success and task closure remain distinct; targeted checks are not full verification.

Approved 2026-11-25 (TASK-029): executors may create local commits on the task
branch within an approved task without separate owner approval; push, PR and
merge still require owner approval of the exact publication HEAD. A handoff is one
package (exact SHA, results or log references, report path). TASK proposals to the
owner are written in Russian.

This process does not waive the full verification/OpenAPI/browser/CI requirements
below. A narrower check is intermediate evidence unless an explicit project decision
changes a gate. Paid calls always need separately authorized scope and budget.
After a task, preserve only new reusable lessons in existing tests/decisions/docs;
no useful new lesson means no new retrospective document. Do not rewrite historical
observations or expectations to produce success. Assess process overhead on the next
2–3 tasks and simplify if steps add no demonstrated value.

## TASK-021 entrepreneur journey

Create/start/initial processing and answer/advance are each one user gesture,
with a separately persisted exact command before every mutation. Refresh only
reads. An interrupted chain exposes explicit continuation or same-key replay.
Confirmation and analysis remain separate gestures.

Entrepreneur drafts use versioned localStorage scoped to the relevant
application/version/attempt/round/base confirmation. Closing a tab preserves
them in this browser/origin. Manager input remains tab-local until TASK-022.
Neither storage shares unsent input across devices or reconciles parallel tabs.
Clearing local data leaves server records intact; applications open by ID.

The existing browser suite includes correction preview/no-op/stale/unsupported
intent, restored unanalyzed correction, exact intermediate replay, tab closure,
ambiguous selection and delayed reads within one application. It saves PNG,
text, DOM HTML and available ARIA attributes in `target/ui-screenshots`.
Selected screens are checked at 1360, 390 and 320 px. Inspect the actual PNGs
before reporting visual QA. Use the full verification script followed by the
separate ui-e2e profile; missing or skipped tests are not PASS.
USER-FIX-1 adds only the explicitly authorized exact `task021-bakery-reviewed` analysis case. The seven previous fixtures, provider and matcher rules are unchanged. The visible default E2E uses the client example and fill-only answer without mandatory card edits. Role routes and old v2/v1 persisted data are covered by regression checks.

## TASK-020 verification additions

The normal script and CI require fresh http-fact-correction-samples.json alongside
all prior captures. It includes correction POST/preview/context, eligibility,
DEMO rejection and populated V9-to-V10/restart responses. Run the existing
verification script first, then the separate ui-e2e profile; do not clean between
capture generation and validation. PostgreSQL test containers and browser use
random ports and isolated data. No owner Compose service/volume is modified.
The manager upgrade test compares every original confirmation column separately
from V10's newly added nullable link; manager product assertions inspect top-level
rows because eligibility now contains related reviews. Browser edge-case providers
use supported prepared inputs so capability gating is exercised honestly.


## Web UI checks (TASK-019)

The ordinary verification below deliberately excludes `*E2ETest.java` from
Surefire execution. It still checks static assets/MIME types, real HTTP config
responses in DEMO and REAL, provider non-interaction and the OpenAPI captures
`http-ui-demo-samples.json` / `http-ui-real-samples.json`.

Run the separate browser suite as a required second step:

```powershell
.\mvnw.cmd -B -Pui-e2e verify
```

The profile includes only `*E2ETest.java`. It must actually execute, with zero
skipped tests; an absent/skipped browser job is not successful verification.
CI runs the profile in the independent `ui-e2e` job. Do not run clean between the
ordinary verification's capture generation and OpenAPI validation. A later browser
run can use the same current target without changing those HTTP capture files.

Test-only dependencies: Selenium Java 4.27.0 and Testcontainers Selenium 1.21.4
(the same pinned Testcontainers version is used for PostgreSQL/JUnit). Browser image:
`selenium/standalone-chrome:4.27.0-20241204`, registry digest observed during local
pull: `sha256:9aea0e8f2b0a90da142082d8d739b9aa996dad922efc00e4084b5b82087b57f7`.
Host port exposure uses Testcontainers' pinned `testcontainers/sshd:1.3.0` helper.
Docker/Maven download these on first use; no host browser/npm install is needed.
Selenium uses real Spring HTTP services and PostgreSQL 17.12; paid providers are
never called. The full prepared path delegates to the production DEMO adapters;
edge cases use explicit test providers, never frontend backend mocks.

Browser screenshots are written under `target/ui-screenshots`; Surefire results
are under `target/surefire-reports`. The suite covers full DEMO, lost committed
responses with same-key/body replay, exact kopecks and values beyond Number's safe
precision, fifth-answer failure/retry, historical materials, conflicts retaining
input, all verdicts, fieldErrors, HTML-like text, storage failure and narrow layout.
Manual visual inspection is reported separately from automated screenshots/tests.

UI code is served from `src/main/resources/static`, with separate API/exact JSON,
concrete command recovery, drafts, entrepreneur, manager and rendering modules.
Runtime dependency lossless-json 4.3.3 is vendored with its MIT license/hash. It
requires no installation. A mode-only read controller is the sole new endpoint.

For TASK-019 local review, an external `handoff.md` and `verification-report.md`
identify exact base/head and tested tree. Antigravity reads Git directly. Do not
start the reviewer, merge or push before independent review/acceptance. The older
review export commands below remain available for other tasks.

## Requirements

- Git and PowerShell 7.4 or newer.
- JDK 21. Set `JAVA_HOME` to the JDK root for the current PowerShell process; do not store a machine-specific path in the repository:

  ```powershell
  $env:JAVA_HOME = 'C:\path\to\jdk-21'
  $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
  java -version
  ```

- Maven Wrapper is committed as `mvnw`, `mvnw.cmd` and `.mvn/wrapper/maven-wrapper.jar`. `.mvn/wrapper/maven-wrapper.properties` pins Maven 3.9.16. The first wrapper run may need network access to download Maven and dependencies. The dependency cache is under `$env:USERPROFILE\.m2\repository`.
- Docker Desktop with a reachable Docker Engine and Compose v2. Integration tests use Testcontainers; the OpenAPI validator runs in Docker and does not require host Python.

## Run both mandatory gates with one command

```powershell
pwsh -NoProfile -File .\tools\verify-all.ps1
```

It runs `tools/verify.ps1`, then `mvnw.cmd -B -Pui-e2e verify` only if the first
stage exited 0. Each invocation writes to its own directory
(`<temp>\bla-verify-all\<timestamp>-<id>`, override the parent with `-OutputRoot`;
never under `target/`, which `clean verify` deletes). It holds one log per executed
stage and `summary.json` with HEAD, working-tree state and each stage's status and
actual exit code. A stage that did not run is `NOT_RUN`. The command exits 0 only
when both stages pass; otherwise it returns the failing stage's exit code (1 if none).
Check that browser tests report zero skipped.

## Run the full local verification

From the repository root or a Git worktree, run:

```powershell
.\tools\verify.ps1
```

The script checks Git, Java 21, Maven Wrapper/cache and Docker CLI/Engine, then runs `mvnw.cmd -B clean verify`. That clean build generates the HTTP captures and fixtures under `target/`. The script checks that every required file exists, is non-empty and was written during this run, builds the existing validator image from `tools/openapi`, and runs its self-tests and HTTP response validation against the captures.

It also runs `tools/test-package-review-secrets.ps1` against the actual exporter's
secret-filter function before Maven. These checks run in CI with PowerShell and
cover quoted credential literals, multiline values, neighboring literals and
source concatenations, without printing fixture credential values. Rule 5 treats
the closing quote of an empty property-name literal followed by concatenation as
source syntax; it still checks literal segments and later assignments. There are
no filename, test-file or password-getter exemptions. Other secret rules remain active.
Quoted credential detection conservatively retains raw closing quotes: a trailing
backslash must not hide YAML/PowerShell values. The same test script also exercises
the real exporter on synthetic old/new Git sides in an isolated temporary repository,
including rejection when only the old side contains a credential-like value.
Credential detection and Java-expression traversal are separate: conservative
raw/escaped value candidates do not determine the traversal cursor. Java quote
and backslash boundaries are checked independently of the credential-length
threshold, including getter arguments before a neighboring literal.

For troubleshooting one stage, the underlying commands are:

```powershell
.\mvnw.cmd -B clean verify
docker build -t loan-assistant-openapi-validator tools/openapi
docker run --rm --mount "type=bind,source=$((Get-Location).Path),target=/workspace,readonly" loan-assistant-openapi-validator --self-test --responses target/http-contract-samples.json --responses target/http-ai-samples.json --responses target/http-ai-real-samples.json --responses target/http-ai-race-samples.json --responses target/http-fact-attempt-samples.json --responses target/http-fact-upgrade-samples.json --responses target/http-fact-dialogue-samples.json --responses target/http-fact-confirmation-samples.json --responses target/http-analysis-samples.json --responses target/http-manager-review-samples.json --responses target/http-manager-upgrade-samples.json
```

Run the validator after `clean verify`: it consumes generated captures and regression fixtures. Running it alone against an old `target/` can validate stale output. GitHub Actions uses the same Maven-then-validator order.

## Common setup failures

- **Wrong Java version:** check `java -version` and `$env:JAVA_HOME`. A `JAVA_HOME` pointing to Java 17 will make Maven use the wrong runtime even if a Java 21 installation exists elsewhere.
- **Wrapper or dependency download fails:** check network access and the Maven cache at `$env:USERPROFILE\.m2`. Do not delete the cache as a first troubleshooting step.
- **Docker Engine unavailable:** `docker --version` only checks the CLI. `docker info` must also succeed; start Docker Desktop or resolve access to its engine before running this verification. Testcontainers and OpenAPI validation cannot pass without the Engine.
- **Missing capture/fixture:** rerun the full script so `clean verify` regenerates all outputs. The script stops before OpenAPI validation when an expected file is absent or stale.
- **Running from another directory:** the scripts locate the repository through Git, so invoking them from a linked Git worktree is supported. The package output must be outside the repository.

## External review package

Create a review bundle from exact commit objects, not the current working files:

```powershell
.\tools\package-review.ps1 -BaseSha <full-base-sha> -HeadSha <full-head-sha> -OutputPath 'C:\review\TASK-014.zip' -VerificationReportPath 'C:\review\verification.md'
```

The output is a ZIP containing all non-excluded head sources, the full base-to-head diff, a change list, the supplied verification report, and a SHA-256 manifest. Add exclusions with an explicit matching mode: `-Exclude 'literal:path/to/file=reason'` matches the exact repository path using ordinal comparison, while `-Exclude 'glob:pattern=reason'` uses PowerShell wildcard matching (`*`, `?`, and bracket character classes). In particular, `literal:config/[sample].json` names brackets literally; `glob:config/[s]ample.json` treats them as a character class. Exclusions apply to sources and diff alike and appear in the manifest with their mode. Default exclusions cover local secrets and generated/local files, including key-like names at any directory depth. Per-file and total source limits fail explicitly rather than truncating or omitting data; raise `-MaxFileBytes` or `-MaxTotalBytes` when reviewing a larger repository. Git submodules and Windows-incompatible paths fail explicitly instead of being skipped. The output path must be outside the repository and must not already exist.

### One text file for browser review

Select `-Format Text` to create a single UTF-8 `REVIEW.txt`. It includes the full filtered diff, full changed head files, explicitly selected head context, exact SHAs, the complete change list (including excluded changes and reasons), and the supplied verification report. Unchanged sources are included only through exact, case-sensitive, repository-relative `-ContextPath` values; no wildcard or automatic context selection is performed. A context path missing from head or excluded by policy fails explicitly. Deleted files have no head source section; their changes are represented by the diff.

In PowerShell 7.4+, run a first review (replace the two commit values and write an accurate verification report first):

```powershell
$base = '<full-first-review-base-sha>'
$head = (git rev-parse HEAD).Trim()
.\tools\package-review.ps1 -Format Text -BaseSha $base -HeadSha $head -OutputPath 'C:\review\first\REVIEW.txt' -VerificationReportPath 'C:\review\verification.md' -ContextPath @('tools/verify.ps1', 'tools/openapi/validate.py', 'tools/openapi/test_validate.py')
```

For a repeat review, use the previous independently checked head as the new base, and a new output directory (existing files are never overwritten):

```powershell
$base = '<previous-checked-head-full-sha>'
$head = (git rev-parse HEAD).Trim()
.\tools\package-review.ps1 -Format Text -BaseSha $base -HeadSha $head -OutputPath 'C:\review\repeat\REVIEW.txt' -VerificationReportPath 'C:\review\verification-repeat.md' -ContextPath @('tools/verify.ps1', 'tools/openapi/validate.py', 'tools/openapi/test_validate.py')
```

Create the output parent directory beforehand. Each section has a JSON header with its kind, original repository path (or metadata/report name), byte count and SHA-256, followed by its exact bytes and a boundary footer. Read the declared byte count before interpreting the footer; source content is never escaped, recoded or shortened. Text mode supports strict UTF-8 (including ASCII, optional UTF-8 BOM and CRLF), rejects invalid UTF-8 and binary/control data, and validates both sides of changed files, including deletions. `-MaxFileBytes` applies to each section; `-MaxTotalBytes` also caps the final text including headers. Unsupported data, exceeded limits and export errors fail before publication and remove staging/partial files. An excluded changed file sets `completeForChangedFiles` to `false` and remains explicitly listed; that output is incomplete for reviewing that file. The existing heuristic secret filter still applies and is not a guarantee of detecting every secret. Verification claims belong to the supplied report: distinguish earlier runs and their tested state from checks of the new head. This command does not generate reviewer instructions.

## TASK-017 product configuration

See docs/api/credit-analysis.md (SPEC-REVISION 2). Default LOAN_PRODUCT_VERSION=working-capital-demo-v1 and LOAN_PRODUCT_ANNUAL_RATE_PERCENT=18.00. A rate change requires a new version. Startup registers immutable terms after Flyway and rejects version reuse with different terms. The calculator uses annuity-monthly-v1 and saves period-based plans; GET does not recalculate. Shared amount/term limits remain fixed by API/DB contracts.

TASK-022 uses an isolated bla-task022 Compose project on localhost:8091 in DEMO. Preserve the existing 8080/8081/8090 projects and their volumes. Run tools/verify.ps1 before the separate -Pui-e2e suite; do not clean between capture generation and validation.
