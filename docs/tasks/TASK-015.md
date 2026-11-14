# TASK-015 — persisted fact dialogue through summary

The public attempt routes now include advance and answers. Confirmation and user editing remain planned. GET attempt/collection project saved questions, original answers, operations and facts without AI work or recovery. Creation replay, answer replay and terminal advance replay preserve their original status, Location and serialized body across subsequent attempt changes.

## Transactions and persistence

V6 adds purpose-discriminated fact operations to ai_extractions without rewriting V4 monthly rows. All purposes share the existing partial unique RUNNING index and permanent budget. Monthly and fact action keys have separate namespaces; fact keys additionally include attempt. Questions and accepted answers are append-only; immutable action results store replay representations. No event framework is used. New application versions supersede COLLECTING, AWAITING_ANSWER and SUMMARY_READY attempts through the existing PUT transaction.

An advance performs independently committed recovery, then at most three reservation attempts. Application locks precede budget locks and operation updates. The adapter executes after reservation commits. Finalization checks RUNNING/deadline using database time, application/version, attempt, state and pinned round. Success updates facts and processedRounds atomically; failures keep accepted answers and completedRounds. Expiry leaves REAL accounting UNKNOWN with the original reserve still counted. A fifth answer is processed before summary publication; a sixth question is invalid.

## ANSWER-LENGTH-1

Validate the original answer before strip, replay or persistence: String.length() <= 10000 UTF-16 units, no U+0000 or unpaired surrogates. Valid surrogate pairs count as two units. answer.strip() must be nonempty and is used only for idempotent body comparison. The first original is retained for adapter input and quote validation; replay with different edge whitespace cannot replace it. Invalid inputs return 400 VALIDATION_FAILED with an answer field error without reserving a key or round. JSON Schema maxLength cannot substitute for this check.

## Explicit DEMO fixtures

Exact saved businessDescription strings (punctuation included):

- Complete: `Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц. Источник: бизнес.` produces SUMMARY_READY at round zero.
- Incomplete: `Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц.` asks for repayment source; exact normalized answer `Источник: бизнес.` produces SUMMARY_READY.
- Five rounds: `Выручка 900000 рублей в месяц. DEMO: пять уточнений.` accepts `Не знаю.` in rounds 1–4 and `Выручка 700000 рублей в месяц.` in round 5. Final summary is incomplete and contains the two contradictory revenue candidates. No sixth question is generated.

Other inputs fail safely; DEMO does not interpret arbitrary text. DEMO proposals use the same shape, provenance, exact-money and capacity validation as REAL. REAL has no DEMO fallback. Test adapters and loopback exercise failures and races; production has no fault controls.

## REAL reserve assumptions — 2026-11-14

Architect-provided official parameters: [model](https://developers.openai.com/api/docs/models/gpt-5.4-mini). Model `gpt-5.4-mini-2026-03-17`, reasoning none, context 400000, input USD 0.75 / output USD 4.50 per million. Fact adapter output cap is 32768 tokens, transport retries disabled, at most two accounted sends, per-send/operation timeout 12/25 seconds. Existing monthly cap/reserve is unchanged.

Full conservative bound: `2 * (400000 * 0.75 + 32768 * 4.50) / 1000000 = 0.894912 USD`. This reserves the full context as possible input plus output; it does not assert both maxima fit the model context together. The global durable budget remains USD 5. New REAL operations pin model, instruction/schema versions, rates and pricing version at reservation. Insufficient full reserve rejects before key/operation writes.

Source <=10000 UTF-16 units; up to five original answers <=10000 each; up to five questions <=2000 each. JSON serialization also includes bounded IDs and rounds; escaped source strings remain bounded without truncation. At this revision the fixed instruction resource is 4316 UTF-8 bytes and schema is 8938 UTF-8 bytes. The user text bound is 70000 UTF-16 units total; worst six-character JSON escaping produces at most 420000 text characters in the serialized FactDialogueInput before bounded structural overhead (and the outer Responses API input-string escaping). The existing maximum-input loopback adapter test exercises all source/question/answer bounds together. The fixed instruction/schema resources and serialized payload are sent with the existing 1 MiB request and 2 MiB response transport caps; decoded output JSON <=262144 UTF-16 units. Each fact has at most 16 candidates, quotes and unresolved text values <=256 units. Capacity failures are saved as safe technical failures and consume no answer round. Provider context overflow remains a technical failure, never truncation.

SETTLED is allowed for proven zero sends or one send with complete valid usage, using the operation's pinned rates and rounding upward to six decimal places. Two sends, invalid/missing usage or uncertainty retain UNKNOWN and the original reserve. Absence of a loopback request is not proof of zero sends.

No paid calls are part of implementation verification.
