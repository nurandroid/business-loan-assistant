# TASK-042 — Fact-attempt reads and interface palette

**Closed on 2026-11-30.** Owner approved implementation on 2026-11-30.
Size S. Branch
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

Executor: Claude (2026-11-30). Branch `task/042-attempt-reads-and-palette`, start HEAD `8585a1a2c76f3c46a436275c465f2233e418c25e` (docs over `cbd8f60`). No migration, API
change, other query change or paid AI call. The final SHA is in the handoff line.

**1. Fact-attempt reads.** `FactAttemptRepository.list` issues, whatever the number of attempts: one SELECT for the attempts, one for all their dialogues
(`fact_questions` left-joined to `fact_answers`, ordered by attempt and round), one for all their operation histories (`ai_extractions` with an attempt id, ordered by
`created_at, operation_id`) and, only when an attempt is CONFIRMED, one for the root confirmations. Single reads (`find`, `insert`) keep `map`; both now share the row mappers
(`dialogueEntry`, `operationView`), so representations are built by the same code. Invalid saved facts still surface as the same SQL-mapping failure.
Test `FactAttemptListQueryCountIntegrationTest` (PostgreSQL 17.12 Testcontainers, DEMO, fixtures through HTTP, not counted) counts executed prepared statements at the JDBC boundary
for the repository call only. **Observed SELECT counts: 4 for one confirmed attempt; 4 for five attempts of which three are confirmed; no statement other than SELECT.** The old
formula `1 + 2N + C` gave 14 for the second case: with the previous `FactAttemptRepository` restored temporarily (`git stash`) the test failed with «Expected size: 4 but was: 14»,
and passes with the change. The same test asserts that `list` equals the per-attempt `find` results as records (fields, ordering, confirmation id), is ordered by creation time,
returns an empty list for an unknown application and that the HTTP list returns the same attempt ids in the same order.

**2. Palette.** `styles.css` defines every concrete color in one `:root` custom-property block (dark green `--green-*`, white, dark/neutral grays `--gray-*`, semantic
`--ok-*`, `--warn-*`, `--bad-*`, `--focus`); everything else, including the former `white`/hex literals, uses `var(--…)`. There are no gradients, shadows or fallback colors in the
file; JS and `index.html` contain no color values. Verdict headings use the existing `data-verdict` attribute: `RECOMMEND_FOR_REVIEW` green, `INSUFFICIENT_INFORMATION` amber, `NOT_RECOMMENDED`
red; errors use the red set, focus rings amber; status labels (badges) keep their text and a neutral green. The former blue `.info` is now neutral gray. Markup, layout, navigation and
behavior are unchanged: `css_structure_check.py` normalises colors away and finds all 201 non-color declarations identical, none removed or added; only color declarations
(including three added color-only ones for `.error-box`, `.success`, `.info` text and the three verdict rules) differ.

**3. Contrast (WCAG 2.2 AA 1.4.3, computed from the CSS variables, 25 pairs, 0 failures; `contrast-results.txt`).** Body text 15.22:1 on cards and 14.02:1 on the page; muted text
8.17:1 / 7.52:1 (6.35:1 on step labels); links 10.26:1 and 9.46:1; status labels (badges) 10.39:1; white on the accent (current nav, steps, primary buttons) 7.55:1; error text on
cards 8.89:1 and in error boxes 7.54:1; success box 7.76:1; info box 13.17:1; verdict headings 9.11:1 (green), 7.98:1 (amber), 8.89:1 (red); warning text on its background 7.12:1; DEMO
hint text 13.74:1. Non-text (1.4.11, threshold 3:1): input border 4.36:1, focus ring 4.57:1 on the page and 4.96:1 on cards, accent border 6.96:1. Disabled buttons keep their
existing 50% opacity (exempt from 1.4.3).

**Legibility at 1360, 390 and 320 px (corrected after the review of `a3d8611`).**
*Invalid evidence withdrawn.* The `-390px.png` and `-320px.png` files in `before\` and `after\` came from headless Chrome `--window-size`, which cannot go below about 500 px of layout
width. They are cropped views of a wider render (the 320 image equals the left part of the 390 image) and are **invalid for any width check**; an `INVALID-390-320-README.txt` in both
directories says so. My earlier statement that I compared before and after screenshots at 390 px had no valid basis and is withdrawn. Only the `-1360px.png` pairs from that set are valid.

*Real narrow checks.* (1) Chrome DevTools device-metrics emulation (`cdp-shots.mjs`, width 390 and 320, `mobile:false`, height 900) on all eight key screens of both roles, full-page
screenshots in `D:\IdeaProject\evaluation-output\task042\after-390\` and `after-320\` with `metrics-390px.json` / `metrics-320px.json`: **innerWidth = scrollWidth = 390 (and 320) on all eight
screens, no horizontal page overflow, no element beyond the viewport outside the `.table-wrap` scroll containers**, smallest text 13 px (the existing `.id` and `small` styles) on the
entrepreneur screens and 14 px on the start and manager screens. (2) The same four screens re-checked by viewport emulation in the built-in browser at 390 px (question, needs-information result,
manager list, manager review): document width 390, no overflow; and at 320 px earlier on four screens. The verdict color computes to the specified `rgb(122, 67, 0)` at both widths.
I viewed the 390 px full-page images of the question, the needs-information result, the manager list and the manager review: headings, status labels, links, form fields, buttons and the
DEMO hint («Для этого учебного примера подготовлен ответ…», dark text on the light green hint) are readable, nothing is clipped, and the primary actions fit the width.

*Observations at 390 and 320 px (layout, not changed by this task; not fixed, no redesign).* (a) The monthly schedule table and the manager list table are wider than the screen and scroll
horizontally inside their own `.table-wrap` (the page itself does not overflow); columns after the third are reached by scrolling the table. (b) In the manager list the business name
link wraps by single letters in its narrow first column («Учебна/я/пекарн/я»), which reads poorly. Both come from existing layout rules (`.table-wrap{overflow-x:auto}`, `a{overflow-wrap:anywhere}`,
the table cell widths); `css_structure_check.py` shows all 201 non-color declarations are identical to the previous `styles.css`, so this task did not cause them. I stopped there and
did not touch the layout; whether they need a separate fix is for the architect and owner.
Not covered: screens other than the eight, a separate on-screen check of the NOT_RECOMMENDED verdict (no DEMO case produces it without the historical correction path; its color is
covered by the contrast table and the CSS rule), and before-versus-after pairs at 390/320 px (the pre-change build was not re-run narrow; the structural identity above stands in for it).

**Screenshots (outside Git).** `D:\IdeaProject\evaluation-output\task042\before\` and `\after\`: matching files `01-entrepreneur-start`, `02-entrepreneur-question`,
`03-entrepreneur-summary`, `04-result-recommend`, `05-result-needs-info`, `06-manager-list`, `07-manager-review`, `08-manager-review-closed`, each `-1360px.png` (valid). The `-390px.png`
and `-320px.png` files there are cropped and invalid (see above); real narrow captures are in `after-390\` and `after-320\`. Taken from the same seeded database of the isolated DEMO stack (project `bla-task042`, port 8110; before = the unchanged HEAD build, after = the
changed build); `seed.ps1`, `shots.ps1`, `css_structure_check.py`, `contrast.py`, `contrast-results.txt` are beside them. The stack is stopped, its volume `bla-task042_postgres-data` kept.
DEMO on 8092, `bla-task023` and the pilot on 8093 were not touched.

**Checks (repository root, no paid traffic).** `git diff --check` clean. `.\tools\verify-all.ps1` PASSED on `8585a1a` plus the uncommitted task changes: verify 352 tests (351 before + the new
test), ui-e2e 41 tests, 0 failures, errors or skips; logs `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261130-152509-d4d6a7b3`. The width follow-up changed only this report (no code, CSS or test), so `verify-all` was not repeated, as directed. `docs/technical-debt.md` marks both items resolved
(documentation only, edited after that run).

## Review and architect decision

**Accepted by the architect on 2026-11-30.** The independent reviewer
approved `e9c1df7c34233eefb299d2ac42058f365126eb5c` after closing the
390 px evidence finding. See `.reviews/TASK-042-review.md`. The owner
reviewed the valid 1360 px before/after screenshots and approved the palette.

Both [technical debt items](../technical-debt.md) are closed. The repository
test measured four SELECTs for one confirmed attempt and four for five
attempts, three confirmed. The palette uses one CSS custom-property block,
retains distinct semantic colors, and met the recorded contrast checks.

The existing business-name link in the manager list wraps within words at
390 and 320 px. This is a separate, non-blocking item. Before the final
demonstration, decide whether to fix it or omit that screen at narrow widths.

The executor's earlier full verification reported 352 backend and 41
browser tests passed. The follow-up review used valid saved viewport
evidence and a documentation diff check. It did not rerun the full suite.
Published through [PR #22](https://github.com/nurandroid/business-loan-assistant/pull/22)
at merge SHA `eb896fc3ffe25e3f154faffdea9874b84fef79f4`. The owner confirmed
`verify` and `ui-e2e` passed on that SHA in
[main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46433627871).
