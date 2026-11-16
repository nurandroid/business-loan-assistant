# TASK-021 — Entrepreneur journey

Status: local implementation; independent exact-SHA review and architecture
acceptance pending. BASE `1f03e193651e352634f4e581251e9d555c020288`, tree
`37ff3305cce941263bc017ce5e50864fdd45900d`. No merge, push or closure in this pass.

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

Use `tools/verify.ps1`, then separately `mvnw.cmd -B -Pui-e2e verify`, without
cleaning between captures and validation. Browser tests use real server commits
before intentionally losing responses. Synthetic providers remain test-only;
the production TASK-019 fixture is unchanged. The external verification report
records actual runs, tested tree, screenshots/DOM/ARIA snapshots and visual QA.
