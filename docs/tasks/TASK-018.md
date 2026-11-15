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
