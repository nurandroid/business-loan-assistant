# TASK-039 — Correct dialogue citation and repayment-source extraction

**Owner-approved and ready for offline implementation on 2026-11-29.**
Complexity M, medium risk. Branch `task/039-dialogue-citation-and-source`,
based on `origin/main` at `086382f63c0fc1f48a661f2700c152483d53f921`.
Carry the TASK-037 closeout records with this branch.

## Executor assignment

1. Inspect the saved, rejected S11Y response referenced in
   [TASK-037](TASK-037.md), its answer history, the active V12 dialogue
   instruction, and the citation check. Explain why a round-2 quotation
   referenced round 1 and why «для семьи, не для бизнеса» became a `KNOWN`
   repayment source. Distinguish what the saved evidence proves about model
   output, instruction, and validation from what remains uncertain.
2. Start with the smallest targeted instruction change for the demonstrated
   issues. Change Java only if an offline reproduction demonstrates a validation
   defect. Preserve rejection of quotations tied to the wrong round and keep
   valid citations accepted. Keep the response schema, Java question order,
   and pre-V12 compatibility. Advance the instruction version if it changes,
   following the existing versioning convention.
3. Use or extend focused offline tests for valid and wrong-round citations
   and for the evidence supporting source classification. The S11Y fixture
   expects `UNKNOWN` before the explicit source answer and `NONE` after it.
   A personal-purpose statement supplies no repayment-source evidence.
   Record what the tests establish about the instruction and application.
   Run the mandatory offline checks, including `git diff --check` and
   `.\tools\verify-all.ps1`.

## Scope and acceptance

- No provider traffic. No changes to the frozen scenarios. S11Y and S12
  remain open for live evaluation.
- Acceptance requires a documented diagnosis of both deviations with limits,
  a minimal correction, passing focused and mandatory offline checks, and
  independent review of the final SHA. The main risk is regression in
  round-bound evidence or repayment-source extraction in other dialogues.
- The executor records changes, exact SHA, commands, actual outcomes and log
  locations, with detailed sanitized evidence outside Git. Send one handoff
  with SHA, result or log references, and the report path. Primary review goes
  in `.reviews/TASK-039-review.md`. External scope review and its package are
  omitted because the change is bounded and primary review can check its scope.
- If the instruction changes, identify whether one or two previously passed
  cases warrant a later live regression check. Consider S07 for citation and
  clarification coverage, and explain the incremental coverage and operation
  count of each proposed case. The architect uses this assessment to propose
  the final live scope and ceiling to the owner after offline completion.

## Executor report

Pending.

## Review and architect decision

Pending.
