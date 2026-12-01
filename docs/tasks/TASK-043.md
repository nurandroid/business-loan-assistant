# TASK-043 — Employer demonstration materials

**Closed on 2026-12-01.** Owner approved implementation on 2026-11-30.
Size S. Branch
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

**Tested revision.** Base `83d8accf5be3472bf0644ea0fa1f4113697d3a87` plus the
uncommitted changes below, which were then committed unchanged. The final commit SHA is
given in the handoff message (a commit cannot contain its own SHA).

**Changed files.** `README.md` (new top sections, English plus short Russian);
`docs/demo-web.md` (three-verdict section); `docs/demo/video-script.md`;
`docs/demo/screenshots/01…10 *.png`; `src/main/resources/ai/credit-analysis-demo-v1.json`
(one added record); `AnalysisResponseValidatorTest.java` (record count 10 → 11).

**Finding on NOT_RECOMMENDED.** The existing prepared `personal` and `disproportionate`
records need application text that the DEMO dialogue never accepts, so they are
unreachable from the UI. One DEMO record was added,
`task043-bakery-personal-purpose` (bakery application with purpose `Личный отпуск`,
stop factor `PERSONAL_CONSUMER_PURPOSE`). No matcher, provider or analysis-logic change.

**Rehearsal.** Isolated Compose project `bla-task043` on port 8094, volume
`bla-task043_postgres-data` removed and recreated before the final run, so it ran from an
empty database. Driven in headless Chrome at 1360 px (CDP script kept outside the
repository). Observed in the UI: bakery → `Рекомендуется к рассмотрению` (payment
55 008,00 RUB); workshop → `Недостаточно информации`; bakery with purpose
`Личный отпуск` → `Не рекомендуется`. Manager flow on the bakery: TAKE, then CLOSE with
comment; the list shows `Рассмотрение завершено`; the entrepreneur sees the comment after
**Обновить статус рассмотрения**. The manager list shows all three verdicts.

**Reproducible steps.** README "Clean-start DEMO" and the table in
`docs/demo-web.md`; recording plan in `docs/demo/video-script.md`.

**Screenshots** (`docs/demo/screenshots/`, 1360 px wide; result pages are full-page):
01 form, 02 question, 03 facts, 04 recommend, 05 manager list, 06 manager detail closed,
07 entrepreneur closing comment, 08 insufficient, 09 personal-purpose form,
10 not recommended. Only the 1360 px manager list is used. I opened 05, 06 and 10 and saw
them render correctly; 01–04, 07–09 were captured but not individually opened.

**Checks.** `.\tools\verify-all.ps1` PASSED: verify 352 tests, 0 failures/errors/skips,
OpenAPI stage passed; ui-e2e 41 tests, 0 failures/errors/skips. Working tree was DIRTY
(the uncommitted changes above). Logs:
`C:\Users\Gulfira\AppData\Local\Temp\bla-verify-all\20261130-192749-1901ddfd`
(`summary.json`). No paid AI calls. Ports 8092/8093, project `bla-task023` and its volume
were not touched.

**Requirements evidence check.** The README claims were taken from
`docs/requirements-evidence.md`, TASK-039 and AI integration. Partial/unconfirmed rows
(budget total, manual scenarios) are described as such. No table row changed.

**Owner corrections after b872554 (docs only; verify-all not repeated).**
1. README: top part through «Кратко по-русски» kept in meaning. The stale per-task
   sections (TASK-007/009/012/017/018/019 and others) were removed and replaced with
   short current sections: Requirements, Run (default 8080, `APP_PORT`), Tests
   (`verify-all`, `ui-e2e`, CI), REAL mode and budget (link to AI integration),
   Database recovery (link) and Project documentation (key documents only). Facts were
   taken from the removed README text, development.md and AI integration.
2. Corpus claim checked: the corpus has exactly 12 scenarios (`evaluation/corpus-v1`,
   `S01`–`S12`; semantic-evaluation.md). But the documents do not show that live runs
   covered all 12 (TASK-039 records unobserved stages). The README now says the corpus
   defines 12 scenarios and live runs covered it only in part.
3. All 10 screenshots were opened and inspected at full size: 01–10 rendered correctly,
   with the expected text and verdicts and no cropping or error screens. None was
   re-taken. Note: 01–03 and 09 show the entrepreneur form/dialogue; 09 also lists
   previous applications in the history block.
4. Video script cues are English (unchanged).
5. Stack `bla-task043` was stopped with `docker compose -p bla-task043 stop`; port 8094
   is free, volume `bla-task043_postgres-data` kept. `bla-task023` (8092) is untouched.
   `git diff --check` is run before the commit.

**Review corrections after 79b8f00 (docs only; verify-all not repeated).**
1. Every `docker compose` command in README, `docs/demo-web.md` now passes an explicit
   `-p` (`bla-demo` for the demo, `bla-local` for the general run), so none can reach
   `bla-task023` or the 8093 pilot. The clean-start block and the Run block set
   `LOAN_AI_MODE=DEMO`; `docs/demo/video-script.md` states the same. The Run block no
   longer uses the default 8080 (it sets `APP_PORT`). No compose commands exist elsewhere
   in `docs/demo/`.
2. README wording: the model proposes facts including monetary ones; Java checks every
   quotation that is provided (an `UNKNOWN` fact may have none); Java computes the
   schedule of the *new loan*. The Russian section matches.
3. Video script step 9 now includes **← К списку**.
No command was executed against Docker in this round. `git diff --check` is run before
the commit.

**Review corrections after d3b6f45 (docs only; verify-all not repeated).**
1. Every `docker compose up/down` in README.md and `docs/demo-web.md` now has
   `-f compose.yaml -p <name>`; README says to run from the repository root and why.
   `docs/demo/video-script.md` has no compose commands and says so.
2. Checked with `docker compose -f compose.yaml -p <name> config --format json` only
   (no `up`/`down`, no containers started; output filtered to project, volume names,
   `LOAN_AI_MODE`, port, so no secrets were printed). Spoiled environment:
   `COMPOSE_FILE` pointing to a decoy file, `COMPOSE_PROJECT_NAME=bla-task023`,
   `LOAN_AI_MODE=REAL` and a dummy `OPENAI_API_KEY`. Test dotenv: a scratch copy of
   `compose.yaml` with `.env` holding `LOAN_AI_MODE=REAL` and `APP_PORT=8092`; also the
   repo root with its real `.env` (not read or shown). Results, all four cases (demo and
   local blocks, scratch and repo root): project `bla-demo` / `bla-local`, volume only
   `bla-demo_postgres-data` / `bla-local_postgres-data`, `LOAN_AI_MODE=DEMO`, port 8094 /
   8096 as set by the block. Control without `-f`: the decoy file was selected, which
   confirms the reviewer's finding and the need for `-f`. The `down` commands use the
   same `-f`/`-p` pair, so they resolve to the same project; they were not executed.
   No `bla-demo` or `bla-local` containers exist.
3. Video script step 9 cue now states what the list shows with default filters
   (current application data and active confirmations, any review state).
8092, `bla-task023` and 8093 were not touched.

**Deviations and gaps.** Screenshots were taken by script, not by hand. No video was
recorded (owner's step). The demo stack on port 8094 is left running for the owner's
rehearsal. README uses a generic `bla-demo` project name; the rehearsal used
`bla-task043`. No external review package.

## Review and architect decision

**Accepted by the architect on 2026-11-30.** The final independent review
approved `0f9497f0068c1a489e1b1784171d5dfc7babf696` and closed the remaining
Compose isolation finding. See `.reviews/TASK-043-review.md`.

The README and recording script reflect the verified workflow and evidence.
The saved rehearsal and screenshots show all three verdicts and the manager
flow. The documented Compose invocations select `-f compose.yaml` and the
explicit `bla-demo` or `bla-local` project. The launch blocks force DEMO
mode. The configuration evidence and saved rehearsal support acceptance.
The final follow-up checked the documentation and configuration evidence.
It did not rerun the full suite or the browser rehearsal. Recording the video
remains the owner's step.

Published through [PR #23](https://github.com/nurandroid/business-loan-assistant/pull/23)
from approved HEAD `f32baf82e0916edeee303fc4ebb7cbca15c9b6db`. Both PR
checks passed and the PR was merged by ordinary merge commit
`54077cbb4164f22e307c847ef8df901a073096fa`. The owner reported green
`verify` and `ui-e2e` on that SHA in
[main CI](https://github.com/nurandroid/business-loan-assistant/actions/runs/46479119603).
