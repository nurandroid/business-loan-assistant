# TASK-023 — Guided DEMO workshop scenario

Status: accepted by the architect, including FIX-1 and FIX-2 (accepted code HEAD
`70e02ae637be6305bcd5e2b463a7590a1388dc61`, tree `4e7461014edb646e1366e5313a22f39a6d9f9011`).
Deferred debts stay open: provider usage accounting, N+1 reads in fact-attempt listing and
the unified color palette (see [technical debt](../technical-debt.md)). REAL v2 behavior is
still not proven by a paid call.
Base: `fcbdfb1f96d1af0fa8411ca4d8a5bf6c9e60a543` (tree `a0a20657de8adab432d6cd236f20d7e6b31f624f`).

## Scope

A second prepared DEMO story next to the bakery: an existing loan whose payment is
unknown, a first INSUFFICIENT_INFORMATION result, a correction to 50000 RUB per month, a
second separate RECOMMEND_FOR_REVIEW result, the manager's conclusion and its display to
the entrepreneur. See the step table in [demo-web.md](../demo-web.md).

## Architecture decision: meaning of `sufficient`

The research (TASK-023 demo check) found that the dialogue validator forbade
`sufficient=true` with `UNKNOWN`, so an unknown payment could only reach the summary
after five answers. The architect redefined the flag: **sufficient means readiness to end the
clarification and hand the collected facts to the person for review; it does not mean
that the financial data suffice for a positive analysis.**

Changed consistently in: `FactDialogueResponseValidator` (the rule is now "no CONFLICT"),
the REAL instruction (`fact-dialogue-instruction-v2.txt`; schema `v1`; v1 kept as history;
`OpenAiExtractionCall` takes the version),
`docs/ai/integration.md`, `docs/api/business-facts-dialog.md` and the OpenAPI description.
`FactDialogueResult.validated` and the transition logic of `FactAdvanceService` did not
change: the service still revalidates every adapter result and moves to SUMMARY_READY only
when sufficient or at round five. What did change in `FactAdvanceService` (FIX-1) is the
recorded instruction version of a new operation: **REAL records `v2`
(`OpenAiFactDialogueAdapter.INSTRUCTION_VERSION`), DEMO keeps `v1`**, as in the metadata
of `DemoFactDialogueAdapter`. Historical note: at the starting commit `7a4ac36` the service
already recorded `v2` for REAL, but also `v2` for DEMO; FIX-1 changed only DEMO from `v2` to
`v1`. Operations stored earlier were not rewritten, and no DTO, schema or migration changed. Kept: structure/type/period/NONE/citation/provenance checks, UNKNOWN as null
without zero or invented evidence, sufficiency/question consistency, five rounds and
mandatory processing of the fifth answer, original answers, versions and idempotency. An
early end with CONFLICT is not allowed. `AnalysisResponseValidator` is unchanged.
No exception for DEMO exists: the DEMO adapter output passes the same validators.

The REAL instruction asks for a useful clarification first and permits ending only when the
person says the information is unknown and repeating the question would add nothing. REAL
behavior is not claimed proven by tests; no paid call was made.

## Data

- DEMO dialogue: isolated exact branch in `DemoFactDialogueAdapter` (constant `WORKSHOP`),
  checked before the older scenarios; they are unchanged. One question, then `Не знаю.` or
  `Не знаю` (after the existing strip); other replies are INVALID_RESPONSE.
- Analysis: records `task023-workshop-unknown-payment` (UNKNOWN → INSUFFICIENT_INFORMATION)
  and `task023-workshop-known-payment-50000` (KNOWN 50000 MONTH → RECOMMEND_FOR_REVIEW)
  appended to `credit-analysis-demo-v1.json`. The matcher and the eight earlier records are
  unchanged. Texts mention no computed ratios; the schedule is the server calculation.

## UI

Two examples on the start form (`fill-demo` kept for the bakery; `fill-demo-workshop`),
inline replace/keep choice for differing input, **Новая заявка** link, a hint for the prepared
answer, an optional DEMO payment substitution (`fill-demo-payment`) that only fills the
existing editor fields, hints for the next step and a link to the payment card after an
unsupported value. No new provenance type: the server records USER_EDIT.
FIX-1: after an unsupported workshop answer (INVALID_RESPONSE with an answer other than
«Не знаю») the UI shows the same explanation of the DEMO limit as for the bakery and a
visible **Начать уточнение заново** button (explicit click only, no automatic send or
restart); the old conversation and original answer are preserved and the new conversation
shows the standard **Не знаю** hint. Other technical errors keep the technical error box.

## Tests

Unit: validator/adapter rule (`OpenAiFactDialogueAdapterTest`), workshop dialogue and
bakery regression (`DemoFactDialogueWorkshopTest`), exact fixtures and prepared-text
consistency (`AnalysisResponseValidatorTest`). HTTP/PostgreSQL: the whole chain
UNKNOWN → 30000 unsupported → 50000 → analysis twice (`FactCorrectionDemoIntegrationTest`).
FIX-1: `FactDialogueHttpIntegrationTest.recordedAndReturnedInstructionVersionMatchesMode`
(API and database: DEMO `v1`; the inherited run in `FactDialogueRaceIntegrationTest` uses a
controlled local REAL adapter, no paid call, and expects `v2`).
Browser (visible actions): `UiBrowserE2ETest` orders 34–38 (38: unsupported workshop answer →
explanation → explicit new conversation → «Не знаю» succeeds, old history intact). Changed expectations: the bakery
button label became **Быстрый пример: пекарня**; the helper `fillDemo()` answers the replace
choice when a custom draft exists. The earlier negative expectation that forbade any early
`sufficient` with UNKNOWN is replaced as a consequence of the decision above.

Known limits: the DEMO story is exact and not general; the open provider-usage debt is not
changed (see technical-debt.md).
