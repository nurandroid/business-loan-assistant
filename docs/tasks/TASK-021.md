# TASK-021 — Entrepreneur journey

Status: local implementation; independent exact-SHA review and architecture
acceptance pending. BASE `1f03e193651e352634f4e581251e9d555c020288`, tree
`37ff3305cce941263bc017ce5e50864fdd45900d`. No merge, push or closure in this pass.

## USER-FIX-1 — limited user-walkthrough corrections

Continues local HEAD `a9edceced93edcc04ea169867de509feedb36b5c` (tree
`c92a1dbcac27ba4fb0e7bae5cd699df3a9566044`). No independent technical review
of the complete TASK-021 diff has occurred; external evaluations of the assignment
are not code review. Preserve existing branches/worktrees and owner data.

Diagnosis A: `DemoFactDialogueAdapter.process` selects the exact incomplete bakery
description and checks each saved answer against `ANSWER` after Java `strip()`.
`бизнес` and `Не знаю` are rejected by that explicit guard, before quote validation;
`unsupported` maps them to INVALID_RESPONSE. The answer remains accepted while
processedRounds stays zero. The prepared complete/FIVE cases have their own rules;
this is not a classification of every INVALID_RESPONSE as unsupported DEMO.

Diagnosis B: the valid answer produces 900000 / 600000 / KNOWN 50000 / `бизнес`.
The historical `task019-dialogue-edited` case matches the same seven application
fields but requires 1500000 / 1000000 / NONE / `Доход бизнеса`. The other six cases
have a description unsupported by this dialogue and different canonical facts.
No unchanged dialogue output matched an old analysis case. Confirmation selection
was correct; capability and pre-reservation rejection were authoritative.

The owner explicitly authorized one appended exact analysis case,
`task021-bakery-reviewed`, for the existing full bakery application and unedited
facts. Its prepared report is marked educational; credit calculation stays on the
server. Registration is the existing JSON-array iteration: no Java provider,
matcher, migration, policy or old fixture changes. Near-miss application fields, facts and product terms remain unsupported. Existing histories/replays are untouched.

The UI provides a fill-only prepared answer next to its single current question,
explains the limited `Не знаю` case, and offers explicit restart after a known
unsupported saved reply. A pending unknown command must be recovered first.
Technical context/history is secondary; the primary path uses unchanged fact
cards and separate confirmation/analysis. Unsupported confirmed facts have an
explicit correction/new-form exit. Role navigation restores each role's route;
all existing draft/command storage formats and keys are preserved.

Final diagnostics, exact final-SHA source lines, HTTP evidence, tested-tree proof
and representative working-block screenshots belong to the external USER-FIX-1
handoff/verification report. Both normal verification and ui-e2e remain mandatory.

## Existing API map

All paths below are relative to `/api`.

| Purpose | Source / command |
| --- | --- |
| Current application version | `GET /applications/{id}` → `dataVersion`; seven-field `PUT` uses `expectedDataVersion` |
| Attempt version | `GET /applications/{id}/fact-attempts[/{attemptId}]` → `dataVersion` |
| Selected confirmation version | `GET /applications/{id}/fact-attempts/{attemptId}/confirmations/{confirmationId}` → `dataVersion` |
| Live confirmation chain | `GET .../{attemptId}/confirmations` → current/root IDs, explicit supersession, launch reasons |
| Current product | `GET /loan-product` → immutable terms and `productVersion` |
| Server mode | `GET /ui/config` → `aiMode`, never inferred from the product |
| Analysis | `POST /applications/{id}/analyses` with selected confirmation's version/ID and current product version; list/specific GET on the same resource |
| Dialogue recovery | Exact keyed replay of `POST .../{attemptId}/advance`; read-only GET of the attempt does not recover |
| Analysis recovery | Exact keyed replay of `POST /applications/{id}/analyses`; specific operation GET only reads |
| Corrections | `POST .../confirmations/{baseConfirmationId}/corrections[/preview]`; separate correction schema, inherited immutable references |
| Review and CLOSE comment | `GET /manager/applications/{id}/reviews/{analysisOperationId}` → reviewStatus, eligibility, actions; filter CLOSE within this exact review |

Saved command bytes/version expectations never change after submission. Initial
confirmation accepts proposal references; correction accepts confirmed references
including server USER_EDIT. Neither client fabricates evidence.
Analysis bodies do not contain `attemptId`: selected analysis membership is
resolved by `confirmationId` in the GET confirmation contexts. No new endpoint
or inferred relationship is needed.

## Visible stages

| Server / local context | Stage | Main action |
| --- | --- | --- |
| New or editing seven-field form | Заявка | Продолжить с помощником / Сохранить изменения |
| COLLECTING, AWAITING_ANSWER, RUNNING dialogue | Уточнение | Continue processing / send answer / read status |
| SUMMARY_READY or correction draft | Проверка | Review and explicitly confirm |
| Confirmation, RUNNING/FAILED analysis | Результат | Get result / read status / explicit retry |
| SUCCEEDED analysis with its review | Рассмотрение | Read result and refresh review |

This is a navigation aid, not a new server lifecycle. Independent attempts are
never superseded merely because another attempt has a later confirmation.

## Boundaries

Same-origin static Vanilla JS and vendored lossless JSON remain. Manager editing
belongs to TASK-022; the complete new prepared teaching story belongs to TASK-023.
No backend changes, paid provider calls, public deployment or owner-service changes.

## Implementation

Existing `api.js`, `commands.js`, `drafts.js`, `entrepreneur.js`, `app.js`,
`view.js` and manager materials rendering are extended. `journey.js` contains
the stage indicator and two concrete sequential gestures; `fact-cards.js`
extracts and extends the existing editor for primary confirmation and corrections.
There is no generic command engine or client lifecycle framework.

Entrepreneur drafts use versioned localStorage keys scoped to application,
dataVersion, attempt, round or base confirmation as appropriate. Manager drafts
retain their existing tab scope for TASK-022. Commands retain separate durable
immutable method/URL/UUID/body snapshots. Draft deletion compares the submitted
draft snapshot, so a late response cannot erase subsequently typed input.
View generation guards cover reads, route canonicalization, action continuations,
replays, and preview responses. Changing correction input invalidates its DEMO
preview; unsupported intent may still be confirmed. No-op is decided by POST.

## Error mapping

`view.js:errorMessage` is the shared small message table; field errors focus the
relevant input. It distinguishes domain codes rather than classifying all 409s.

| State / code | Meaning shown | Explicit next action |
| --- | --- | --- |
| VALIDATION_FAILED | Correct marked fields; input retained | Edit and submit |
| Network / abort | Outcome unknown; server may have committed | Read state / exact replay |
| RUNNING / OPERATION_IN_PROGRESS | Processing continues | Read status; no new automatic launch |
| FAILED / INVALID_RESPONSE | Technical failure, no credit refusal | New permitted processing command |
| DATA_VERSION_CONFLICT / CONFIRMATION_SUPERSEDED | Context changed, original draft retained | Inspect live context; no automatic rebase |
| NO_FACT_CHANGES | No change, no new record | Continue editing or discard draft |
| DEMO_UNSUPPORTED_INPUT | No prepared result for these inputs | Save correct facts; no fallback result |
| AI_BUDGET_EXCEEDED | Data saved, processing unavailable | Return later explicitly |
| Browser storage failure | Request not sent; input on screen | Restore browser storage, submit explicitly |

## Verification protocol

### USER-FIX-2 (targeted review follow-up)

FAILED analysis keeps its explanation and explicit retry in the main work area;
RUNNING keeps its status check there. A known failure permits a new guarded
command, while an unresolved command requires exact replay. SUCCEEDED remains
the main saved result. Navigation preferences validate object and route types,
and preference failure cannot suppress command recovery.

The four published BASE session drafts (`new`, `application.<id>`,
`answer.<attempt>.<round>`, `facts.<attempt>`) can be read only with a known
shape and matching server scope, when the corresponding v2 draft is absent.
An edit retains its explicit BASE expectedDataVersion; answer and facts use
the selected server attempt and round. Original session keys remain intact.
An explicit v2 null prevents a successfully cleared draft from reappearing;
failed storage writes retain the source and visible input without a success
claim. Commands and immutable snapshots are unchanged. The fill-only unknown
answer now uses the existing FIVE literal `Не знаю.`.

Use `tools/verify.ps1`, then separately `mvnw.cmd -B -Pui-e2e verify`, without
cleaning between captures and validation. Browser tests use real server commits
before intentionally losing responses. Synthetic providers remain test-only;
the production TASK-019 fixture is unchanged. The external verification report
records actual runs, tested tree, screenshots/DOM/ARIA snapshots and visual QA.
