# TASK-042 — Fact-attempt reads and interface palette

**Owner-approved and ready on 2026-11-30.** Size S. Branch
`task/042-attempt-reads-and-palette`, based on `origin/main` at
`cbd8f60ab4e3e39f9e7b63cf6b62c65d38f74734`. Carry the TASK-041 closeout
records in this branch.

## Executor assignment and acceptance

1. Batch the related reads for `FactAttemptRepository.list`. Add a focused
   integration test that counts actual SQL SELECT statements for the
   repository call with one attempt and with several attempts, including
   confirmed attempts in both cases. Exclude fixture setup from the count.
   The count stays constant and is at most four. Preserve response fields,
   ordering and saved representations.
2. Unify the existing palette around dark green, white, dark gray and
   neutral shades. Keep distinct semantic colors for
   `RECOMMEND_FOR_REVIEW`, the needs-more-information status (existing
   API value `INSUFFICIENT_INFORMATION`), `NOT_RECOMMENDED`, errors and
   warnings, using green, amber and red or equivalent distinguishable hues.
   Keep the existing status labels. Define every concrete UI color in one
   CSS custom-property block. Elsewhere, reference those variables for
   colors, including in gradients, shadows and fallback values.
3. Preserve markup, layout, navigation and UI behavior. Check legibility of
   text, links, status labels and DEMO hints at 1360, 390 and 320 px. Record
   foreground/background contrast for body text and status labels against
   [WCAG 2.2 AA criterion 1.4.3](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html).
   Capture matching before/after screenshots of key entrepreneur and manager
   screens at 1360 px and place them outside Git in
   `D:\IdeaProject\evaluation-output\task042\` for owner review.
4. Run the mandatory offline checks. Record the exact SHA, observed SELECT
   counts, contrast results, before/after screenshot paths and verification
   results in the Executor report. Hand off the SHA, results or log references,
   and report path together. No external review package is planned for this
   small task.

## Constraints and exclusions

No paid AI calls. Use isolated local evaluation, preserving DEMO on 8092,
Compose project `bla-task023` and its volume, and the pilot on 8093 with its
data and UNKNOWN reserve. Exclude migrations, API changes, optimization of
other queries, redesign and final demonstration materials.

## Executor report

Pending.

## Review and architect decision

Pending.
