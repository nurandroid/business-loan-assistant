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

**Legibility at 1360, 390 and 320 px.** At 1360 and 390 px I compared the before and after screenshots. A headless Chrome screenshot cannot go below about 500 px of layout width, so
its «320 px» images are cropped views of the same layout before and after; the real 320 px check was done by emulating a 320 px viewport in the built-in browser on the entrepreneur
start form, the needs-more-information result, the manager list and a manager review: no horizontal overflow (document width 320), the verdict color computes to the specified
`rgb(122, 67, 0)`, and text, links, status labels and the DEMO hint are readable (screenshot of the result screen viewed). Not covered: every screen at 320 px, and a separate
check of the NOT_RECOMMENDED verdict on screen (no DEMO case produces it without the historical correction path; its color is covered by the contrast table and the CSS rule).

**Screenshots (outside Git).** `D:\IdeaProject\evaluation-output\task042\before\` and `\after\`: matching files `01-entrepreneur-start`, `02-entrepreneur-question`,
`03-entrepreneur-summary`, `04-result-recommend`, `05-result-needs-info`, `06-manager-list`, `07-manager-review`, `08-manager-review-closed`, each `-1360px.png` (also `-390px.png`,
`-320px.png`, see above). Taken from the same seeded database of the isolated DEMO stack (project `bla-task042`, port 8110; before = the unchanged HEAD build, after = the
changed build); `seed.ps1`, `shots.ps1`, `css_structure_check.py`, `contrast.py`, `contrast-results.txt` are beside them. The stack is stopped, its volume `bla-task042_postgres-data` kept.
DEMO on 8092, `bla-task023` and the pilot on 8093 were not touched.

**Checks (repository root, no paid traffic).** `git diff --check` clean. `.\tools\verify-all.ps1` PASSED on `8585a1a` plus the uncommitted task changes: verify 352 tests (351 before + the new
test), ui-e2e 41 tests, 0 failures, errors or skips; logs `C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261130-152509-d4d6a7b3`. `docs/technical-debt.md` marks both items resolved
(documentation only, edited after that run).

## Review and architect decision

Pending.
