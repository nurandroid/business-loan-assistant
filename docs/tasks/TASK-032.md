# TASK-032 — Identify each dialogue-rule rejection in server diagnostics

**Owner-approved and ready for execution.** Complexity S, low risk.
Branch `task/032-dialogue-rejection-diagnostics` starts at verified `origin/main`
`bb182a9a822c7587113218101edf632e7d722086`.

## Scope and acceptance criteria

Address the diagnostic gap in [S12-DIALOGUE-RULE](../technical-debt.md).
The existing two validator sites cover four distinct rejection conditions.
Give each its own fixed internal reason code:

| Existing rejection condition | Internal reason |
| --- | --- |
| Before the round limit, `sufficient=true` with a question | `SUFFICIENT_WITH_QUESTION` |
| Before the round limit, `sufficient=false` without a question | `INSUFFICIENT_WITHOUT_QUESTION` |
| A question at the round limit | `QUESTION_AT_ROUND_LIMIT` |
| `sufficient=true` with any fact in `CONFLICT` | `SUFFICIENT_WITH_CONFLICT` |

Retire the generic `DIALOGUE_RULE` code. Route every condition formerly covered
by it to its dedicated code. Preserve the existing validation order, acceptance
rules, public `INVALID_RESPONSE`, operation history, and accounting. Keep the
existing server event limited to the operation UUID and allowlisted reason.
Exclude raw responses, input, answers, and citations. No changes to prompts,
schemas, dialogue planning, or provider configuration are in scope.

Use local provider stubs to cover all four conditions and verify the exact
server diagnostic and the safe public error. Reuse existing tests and keep their
privacy and no-duplicate-log assertions. Update affected diagnostic documentation.

## Verification and follow-up

Run focused offline checks, `git diff --check`, and `tools/verify-all.ps1`.
Obtain independent exact-SHA review in a separate Codex GPT-6.2 Sol session at
High reasoning, with the report at `.reviews/TASK-032-review.md`. No external
review package is needed. Follow the usual owner approval, PR and merge-SHA CI.

This task authorizes no paid requests. After publication, separately request
approval for the two outstanding canonical S12 runs on v4. To close TASK-030-S12,
both must reach the summary with `UNKNOWN` in the operation and public summary.
A future rejection by any of the four checks should identify the exact condition.

## Executor report

Pending implementation and verification.

## Review and architect decision

Pending independent review and architect acceptance.
