# TASK-035 — Map requirements to acceptance evidence

**Owner-approved scope.** The owner approved the requirements table as the next
completion stage and directed work to proceed after TASK-034 CI was green.
Complexity M, low implementation risk, because this is a cross-product evidence
audit with no runtime changes. Branch `task/035-requirements-evidence`, based on
`1e8a5713fd9ba88216fe73a82fe89aeed8ea9517`.

## Acceptance criteria

- Map every requirement in `docs/requirements.md` to a task, test, live observation,
  review or a stated evidence gap. Use confirmed, partial or unconfirmed.
- Distinguish local/loopback evidence from live model observations. Identify the
  current baseline and historical version limits, explicit exclusions, and any
  mismatch between current behavior and the requirements wording.
- Identify the checks or owner decisions still needed for final acceptance.
  Selecting and running paid scenarios, backup rehearsal, and producing the final
  demonstration belong to later stages. No paid calls or runtime changes here.
- Record the owner's approved clarification rule in `docs/requirements.md` and
  `docs/decisions.md`: Java selects the topic, the fixed question template, and
  when to present the summary. The model extracts facts and interprets answers.
  Keep the four approved topics in order and align the evidence table. Changes
  to the provider response contract and validation are outside this task.

## Evidence and review

Deliverable: [requirements evidence table](../requirements-evidence.md).
Verify coverage and links, run `git diff --check` and full local verification
before publication, and obtain independent exact-SHA review. The default primary
review report goes in `.reviews/TASK-035-review.md`. No external review package is
planned. The architect will record the scope-review decision and acceptance.

## Executor report

Initial table prepared from the published baseline and saved task evidence.
Local gate and independent review results are pending.

## Review and architect decision

Pending independent review and acceptance.
