# TASK-043 — Employer demonstration materials

**Owner-approved and ready on 2026-11-30.** Size S. Branch
`task/043-employer-demo`, based on `origin/main` at
`eb896fc3ffe25e3f154faffdea9874b84fef79f4`. Carry the TASK-042 closeout
and technical-debt records in this branch.

## Executor assignment and acceptance

1. Prepare reproducible fictional DEMO inputs and rehearse from a clean,
   isolated environment. Show `RECOMMEND_FOR_REVIEW`,
   `INSUFFICIENT_INFORMATION` and `NOT_RECOMMENDED` in the UI. Demonstrate
   the path from application submission to manager review closure at least
   once. Reuse the bakery and workshop examples. For `NOT_RECOMMENDED`,
   first try the existing prepared data and document a reproducible UI
   route if available. If it cannot be reached, add only the missing DEMO
   data needed to reach the prepared negative verdict and rehearse the route.
2. Update README in English with a short Russian section. Start with a
   plain-language “Why this project is interesting” section. Explain that
   AI proposes facts with quotations and Java checks each quotation against
   its declared source or answer round. Explain that this check prevents
   acceptance of invented quotations while a real quotation can still be
   attached to the wrong fact. Describe paid-call budget enforcement and
   the documented real-model evaluation, including unrelated texts and
   observed mismatches. Explain the architect, executor and independent
   review roles under owner control. Link to project evidence and use
   documented facts and metrics only. Explain clean-start DEMO steps,
   distinguish prepared DEMO responses from REAL observations, and identify
   the verdict as preliminary.
3. Capture screenshots showing all three verdicts and the manager screen.
   Show the manager list only at 1360 px in the materials and video script.
   Prepare a short recording script for the owner with actions and spoken
   cues. The owner reviews the materials and records the video.
4. Record the exact tested revision, observed verdicts, completion of the
   manager flow, reproducible steps, and screenshot and script locations in
   the Executor report. Check the demo against the requirements evidence
   table and run the applicable mandatory offline checks. Hand off the
   exact SHA, results or log references, and report path together. No
   external review package is planned for this small task.

## Constraints and exclusions

Use isolated DEMO with fictional data. Preserve port 8092, Compose project
`bla-task023` and its volume, and the pilot on 8093 with its data and UNKNOWN
reserve unless separately authorized. No paid AI calls. Exclude redesign,
narrow manager-table fixes, changes to analysis logic, and video recording
or editing by the executor.

## Executor report

Pending.

## Review and architect decision

Pending.
