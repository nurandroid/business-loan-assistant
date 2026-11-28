# TASK-035 — Map requirements to acceptance evidence

**Closed.** The owner approved HEAD `085b921c38b0d32e9aba2b9699e6ba9fbccc1d2a`.
[PR #15](https://github.com/nurandroid/business-loan-assistant/pull/15) merged to
`main` at `47fa5153cc5ae2fa99722d36b130ffc1488ebf6c`. Both `verify` and `ui-e2e`
passed on the [merge SHA in main](https://github.com/nurandroid/business-loan-assistant/actions/runs/46144521912).
The owner approved the requirements table as the next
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
review report goes in `.reviews/TASK-035-review.md`. No external review package
or separate scope review is planned. The changes are documentation only, and
the primary review covers evidence quality, scope, and the owner-approved plan.

## Executor report

The architect prepared the table from the published baseline and saved task
evidence. The table has 43 entries (26 confirmed, 16 partial, 1 unconfirmed).
Local link targets exist and `git diff --check` passed. The accepted clarification
rule and revised schema-before-live-evaluation sequence are recorded in the
requirements, decisions, table, and project status.

`tools/verify-all.ps1` passed on clean `5f0d5a6105ea1cc8f1c5bb2fc41c8aa4347a620d`.
Both `verify` and `ui-e2e` exited zero, with 2201 HTTP responses validated and
41 browser tests passing with no failures, errors, or skips. Logs and summary:
`%TEMP%/bla-verify-all/20261128-135352-8159c4cf`. This follow-up adds only the
verification record. No live evaluation was performed. Independent review is pending.

Documentation rework after review of `3c240e7`: the live V12 criterion now
checks incompleteness after eligible topics are exhausted. The five-answer
boundary remains an offline compatibility check. The matrix explicitly covers
negative-verdict justification for businesses under three months and cites the
observed TASK-006 Compose restart. Runtime files and the corpus are unchanged.

Final-tree verification (executor, 2026-11-28): `git diff 5f0d5a6..137b7c0` changes only
`docs/decisions.md`, `docs/requirements-evidence.md`, `docs/requirements.md` and this TASK,
and `git diff --check` over that range is clean. `.\tools\verify-all.ps1` was rerun on the
clean tree at `137b7c0cc47fbace124ba311b8b285ca98ac1a46`: exit 0, summary PASSED. Stage
`verify` exit 0: secret-filter 99, packaging 31, Maven 321 tests, OpenAPI 165 schemas / 2201
responses VALID, 0 failures/errors/skipped. Stage `ui-e2e` exit 0: 41 tests, 0
failures/errors/skipped. Logs and `summary.json`:
`C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261128-142634-5e27f0b1`. This record
commit changes only this file. No live evaluation was performed.

## Review and architect decision

Independent repeat review passed for the corrected documents at
`137b7c0cc47fbace124ba311b8b285ca98ac1a46` and for the executor's verification
record at `e7dbd63a4aa37c937eb5096577d6697bfda363d9` on 2026-11-28.
Report: `.reviews/TASK-035-review.md`. Both full local gates passed on the
clean corrected tree. The follow-up review checked the recorded results
against the stage logs. No live model call was made.

Architect decision: accepted as the evidence baseline for final acceptance.
The table distinguishes verified evidence from open requirements. After
publication, propose the V12-only model response schema task. The final live
checks follow that task and require separate owner approval.
