# Application-linked monthly revenue extraction

TASK-009 implements the [TASK-008 contract](../tasks/TASK-008.md). POST starts or
replays one operation for the current immutable application version. GET reads
the persisted operation. The input is the saved `businessDescription`; the
client supplies only `dataVersion` and a UUID idempotency key. Results and
errors belong to the operation and never alter draft answers or create a new
version. The server selects DEMO by default or REAL when `LOAN_AI_MODE=REAL`.

V4 adds `ai_extractions`, a unique `(application_id,idempotency_key)` mapping,
a partial unique index for one RUNNING operation per application, a foreign key
to the immutable snapshot and a single-row `ai_budget` table. The latter is
inserted once during migration with a $5 limit and is never overwritten on
startup. V1–V3 are unchanged.

After request parsing and field validation, a short preflight transaction
locks the application, compares any existing extraction key, and commits
recovery of genuinely expired RUNNING work. A completed matching key replays
its saved result. A new-key action begins only after the preflight has committed
and released its locks. It locks and re-reads the current application, key and
version, then locks the budget row for REAL. It sums persisted SETTLED estimates
plus RESERVED/UNKNOWN amounts, rejects insufficient capacity before inserting
anything, and commits the RUNNING operation and application state together.
An action rejected for stale version or budget rolls back only its own writes;
the earlier recovery stays committed. If expiry crosses the phase boundary,
the action rolls back, recovery runs separately, and all action preconditions
are read again. Each HTTP request makes at most three internal business-action
attempts. If the third also encounters an expired operation, a final separate
recovery commits without a fourth attempt, and the endpoint returns 409
`OPERATION_IN_PROGRESS` with empty `fieldErrors` and a safe request-to-retry
message. These attempts do not repeat a provider call or retain rejected keys,
operations, snapshots or reservations. PUT follows the same recovery/action split after normalized
field validation; completed PUT replays remain stable. The model runs only
after the action commit, outside a DB transaction. Finalization takes the application lock,
then the budget lock, then conditionally updates the same RUNNING operation
only while `clock_timestamp() < created_at + interval '60 seconds'`. The
application returns to IDLE in that same transaction. Recovery uses the inverse
DB-time condition and saves FAILED/PROCESSING_INTERRUPTED. A late provider
completion cannot change the terminal result, application state or accounting.
All application/budget row waits are bounded by a three-second transaction-local
lock timeout. No lock is retained across the recovery/action boundary.

REAL reservation is $0.604608 per operation: two possible sends, each charged
at the full published 400,000-token context-window input ceiling and 512
output-token limit, with pinned standard rates $0.75 and $4.50 per million
tokens. Formula: `2 * (400000 * 0.75 + 512 * 4.50) / 1000000`. This is a
conservative upper bound, not an expected price or invoice. The 10,000 UTF-16
source, fixed instruction, strict schema and request overhead all fit inside
the model's input ceiling; using the whole ceiling avoids a speculative
tokenizer estimate. [Model specifications and prices](https://developers.openai.com/api/docs/models/gpt-5.4-mini)
were checked on 2026-11-14. Pricing version and rates are pinned per operation.

One send with both usage counts can settle an estimated cost, rounded upward
to six USD decimals. A proven zero-send failure settles at zero. If any
possible send lacks complete usage, accounting becomes UNKNOWN and the full
reserve stays counted.

**TASK-024 (per-send ledger).** The earlier TASK-009 limitation "usage only for
the last response" is closed for new operations: every possible send is written to
`ai_provider_sends` before it happens, and the operation settles the sum of all
sends only when each has complete, nonnegative, in-bound usage (CEILING, six
places, never above the reserve). Two sends with complete usage settle at the sum;
a failed first send (no usage) followed by a successful retry stays `UNKNOWN`.
Zero requires an adapter-proven failure before any possible send plus an empty
ledger; absence of observed traffic is not proof. `metadata.sends` is the ledger
count; token counts are totals, null unless every send is complete. Expiry/crash
recovery keeps `UNKNOWN`; a late send callback cannot change a terminal operation.
The same rule governs fact dialogue and credit analysis. Response shapes are unchanged.
The local limit is a guard for these estimates, not a guarantee about actual
provider billing. Manual limit changes are documented in the README.

DEMO accepts exactly these saved descriptions:

| Description | Result |
| --- | --- |
| `Месячная выручка — 900000 рублей. Расходы — 600000 рублей` | 900000 RUB, full sentence as evidence |
| `Выручка пока не указана.` | Unknown amount and evidence |

Any other description yields saved FAILED/DEMO_UNSUPPORTED_INPUT. DEMO sends no
HTTP request and consumes no budget. Existing keys replay their original mode
and result after a server mode change.
