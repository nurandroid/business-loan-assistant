# TASK-018 — Manager review workflow

Base: `96f41940045b9ce0cd581310a53723e573ec2587` (accepted TASK-017).
Branch: `task/018-manager-review`. Independent review and owner acceptance of the
exact implementation SHA are pending. No merge or push belongs to this task.

Delivered: manager list/materials/TAKE/CLOSE/action GET, V9 append-only action and
completed replay storage, strict OpenAPI and HTTP/PostgreSQL verification. A review
belongs to one successful analysis and preserves its exact application version,
attempt, confirmation, product, report and repayment plan. reviewStatus is separate
from lifecycle/AI/verdict. Historical reads/replay remain available; new historical
actions are forbidden. MANAGER_DEMO is a demo role; CLOSE is not a credit decision.
UI, authentication, employee allocation, reopening, new AI/scoring and generic
workflow engines remain outside scope.

See [manager contract](../api/manager-review.md) and [OpenAPI](../api/openapi.yaml).

Run existing tools/verify.ps1 for environment checks, clean Maven verify, fresh
captures, Docker OpenAPI validation and validator self-tests. New tests cover
observed database lock waits, snapshot reads, rollback, populated V8 upgrade and
new Spring contexts over retained data. No paid provider calls are made.

The external verification report records actual commands, tested state, final
SHAs, counts and limitations. After checks the existing tools/package-review.ps1
exports Text format from exact Git objects with explicit unchanged context.
The final handoff supplies commit, verification report and review package paths.

During handoff the owner explicitly authorized correcting rule 5's false positive
for Java property-name concatenations in the existing exporter. Raw-byte checks
covered all three affected sources before changing detection. The correction and
its PowerShell regressions are included in this task's diff and review package;
no rule is disabled and no file/getter exemption is used. The same checks run in
tools/verify.ps1 and CI, including multiline and neighboring credential literals.

## FIX-1 — conservative quoted-credential boundaries

Independent review of `65d2f6c42e769c39f055ab50eaa64c8fa2360618` requested changes
only to the exporter: unconditional backslash escaping discarded closing quotes
in YAML/PowerShell credential values. New regressions first reproduced seven
failures on that detector. The fix retains a raw closing-quote boundary; an
escaped interpretation may additionally detect a longer value without discarding
the raw candidate or assuming one format's escape rules. Java property-name
concatenation handling and all secret rules remain active, with no file/getter
exemptions or universal language parser.

FIX-1 verified 63 detector cases and 14
packaging assertions against the actual exporter in an isolated temporary Git
repository. These include old-only/new-only/neighbor credential rejection,
old-side exclusion from both diff and sources, and complete Java-source export.
Only synthetic fixture values are used. No Java, API, database or application
test behavior changes. The full 170-test Maven/Docker/OpenAPI evidence belongs
to the preceding implementation HEAD; FIX-1 uses targeted checks and fresh review
packaging. The external FIX-1 verification report records the new exact SHA.

## FIX-2 — separate credential detection from Java traversal

Independent review of `cf20545508e809ba99768d646e07e372fdae84dd` found that a
long raw quote candidate could terminate traversal inside an escaped Java getter
argument and hide the following credential-like literal. Regressions were added
first: eight detector assertions and twelve real-exporter assertions failed.

`Get-JavaLiteral` now supplies the traversal end using quote/backslash structure,
without any credential-length cutoff. `Test-CredentialLiteral` separately tests
raw and escaped candidates conservatively. This retains FIX-1 YAML/PowerShell
trailing-backslash detection and the original Java false-positive correction.
No universal parser, disabled rule or blanket exemption is introduced.

The full secret-filter script now passes 99 detector checks and 31 packaging
assertions: the exact reproduction, threshold-adjacent argument lengths, odd/even
backslashes, embedded quotes, multiple string arguments, old-only/new-only exports
with required context, and omission of values from policy-filtered diff/sources.
Refused exports leave no published or partial output. Only synthetic values are
used. Scope remains the packaging tool, its tests and necessary documentation;
Java/API/DB/manager behavior is unchanged. No full Maven/Docker rerun is required.
