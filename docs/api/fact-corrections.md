# Fact corrections and live material eligibility (TASK-020)

Accepted TASK-020 backend contract at the supplied TASK-021 base.
OpenAPI is the machine-readable schema. TASK-021 adds the entrepreneur correction
workflow; manager workspace redesign and the full new teaching story remain
TASK-022/023. See [TASK-021](../tasks/TASK-021.md) for its local handoff status.

## Commands and reads

- `POST /api/applications/{id}/fact-attempts/{attemptId}/confirmations/{baseConfirmationId}/corrections`
  accepts `FactCorrectionRequest`: positive int32 `expectedDataVersion` and four full
  fact intentions under `facts`. UUID `Idempotency-Key` is required. Success is 201
  with the new immutable confirmation and its canonical confirmation GET Location.
  Only the new body has `supersedesConfirmationId`.
- `POST` at the same path plus `/preview` accepts the same body without requiring
  a key and returns 200 `FactCorrectionPreview`: `baseConfirmationId`, `changedFacts`,
  `hasChanges` and `analysisCapability` (`mode`, `productVersion`, `supported`, `reason`).
- `GET /api/applications/{id}/fact-attempts/{attemptId}/confirmations` returns
  `ConfirmationContext`: application/attempt/version identity, root/current IDs,
  chain nodes with predecessor/immediate successor, related operation IDs/statuses/
  product versions/review statuses, and active-product launch availability/reasons.
  Empty, unconfirmed attempts have null root/current IDs and an empty node list.

Correction references are assertions against the specified base's immutable
candidates, including its inherited server USER_EDIT. Initial confirmation still
accepts only proposal SOURCE_TEXT/USER_ANSWER references; it has a separate parse
entry point and preserves its earlier contract. Unknown fields, wrong JSON types,
duplicate raw keys and malformed UUIDs are invalid before replay. Valid-looking
forged evidence fails `VALIDATION_FAILED` before replay when the base exists.

The key namespace is application + FACT_CORRECTION + UUID, independent of initial
confirmation, manager, analysis and other command namespaces. Identity contains
the attempt and base path, expected version and canonical full request. A different
identity returns `IDEMPOTENCY_KEY_CONFLICT`, including across attempts of one
application. Matching terminal replay returns the original status, Location and
body bytes before live checks, also after replacement, PUT and restart. Validation
and immutable reference checks precede replay; replay is checked again after the
shared application row lock. The new node, key identity and response commit together.

For a new command, historical versions fail `DATA_VERSION_CONFLICT`; replaced
bases fail `CONFIRMATION_SUPERSEDED`; a material no-op fails `NO_FACT_CHANGES`.
Failures occupy no key. There is no automatic rebase. Corrections require DRAFT
but permit RUNNING without recovery or budget interaction.

## Facts, sources and audit

Comparison uses state, exact value, period, conflict description and effective
selected evidence before inserting a new audit candidate. Numeric scale and
candidate ordering are irrelevant. Strings retain their exact meaning/spelling;
UNKNOWN, NONE and KNOWN zero remain distinct. Incompatible selected claims must
still satisfy conflict rules. An unchanged fact is copied as saved, including
its inherited edit and original evidence representation.

After rebuilding the server audit, the complete effective fact is compared again
using the same scale/order-independent comparison. Omitting an inherited
USER_EDIT is not a material change when the rebuilt fact is equivalent to the
base. The whole unchanged base fact is copied and is excluded from changed_facts;
its audit ownership stays with the ancestor. A pure audit rebuild returns
NO_FACT_CHANGES without a successor/key or loss of material eligibility. Actual
source/answer evidence changes still count, even when the selected value is equal.

For an exactly unchanged KNOWN text value, selected immutable evidence already
accepted in the base is retained. Primary confirmation may have accepted that
evidence using case/whitespace-insensitive support (for example source `business`
with confirmed value `BUSINESS`). Omitting USER_EDIT must not make the stricter
correction filter discard the selected source and invent a change. This narrow
inheritance rule runs after immutable reference validation and does not normalize
fact values. Changed text values/states still use strict correction filtering;
explicitly deselected sources stay removed, and forged references remain invalid.

A changed fact receives one new server USER_EDIT, plus at most 16 selected
supporting SOURCE_TEXT/USER_ANSWER candidates. Older edits and rejected evidence
remain reachable through immutable ancestors; repeated corrections do not grow
active candidate arrays beyond 17. The existing proposal operation remains the
source operation for the entire chain. No synthetic attempt, conversation,
answer, round or AI operation is created. Audit ownership follows each node's
`changed_facts`, actor and confirmation time; an inherited edit is not attributed
to a later node merely because it appears there. A new audit can have the same
candidate value as an ancestor after an evidence-only change.

Attempt GET/list `confirmationId` always identifies the root. It never silently
switches to the latest node. The context read identifies the current node. Specific
confirmation GET and old command responses remain the exact saved bytes; neither
`supersededBy` nor a replacement status is injected into old bodies.

## Material availability and concurrency

Only a successful correction commit supersedes its direct parent and ancestors
in that attempt's chain. Other attempts keep independent roots. A newer analysis
alone never supersedes a confirmation. No manager action is automatically CLOSED.

New TAKE/CLOSE and new analysis reservations for every product version reject
ancestors with `CONFIRMATION_SUPERSEDED`. Existing command replay remains available.
Application row locking serializes correction with TAKE/CLOSE, PUT and reservation.
An earlier CLOSE remains history; an earlier correction prevents a new CLOSE.
V10 adds corresponding PostgreSQL insert guards, partial root/successor/key indexes,
same-application/attempt/version FK and source-operation/round guards. Immutable
rows cannot be rewired into cycles. A recursive read-only view projects chain links.

Already reserved analysis keeps its saved input, status, accounting and reservation.
It may finish successfully after correction, and its history remains readable;
new actions on that result are unavailable. Correction never releases the shared
RUNNING mutex. New analysis must wait; no analysis is started automatically.
Finalization/recovery and application → budget → operation lock ordering remain
unchanged. Providers are invoked outside transactions and DB locks.

Manager list/detail add `eligibility`, with independent supersededness, immediate/
current successor IDs, TAKE/CLOSE availability and reasons, and every successful
review in the same chain (operation/confirmation/product/status). The queue remains
one SQL projection without loading complete reports or dialogues. Existing
`scope=current|all` continues to select dataVersion. New optional
`confirmationScope=active|all` defaults to `all`; `active` excludes replaced nodes.
The existing `status` review-status filter remains independent. An unanalyzed
successor never becomes a fictional successful review.

## Capability preflight

Preview and context are read-only REPEATABLE_READ snapshots. They do not invoke
providers, recover expired operations, write DB rows or reserve budget. The same
production DEMO matcher implements preview support, the authoritative check
before a new DEMO analysis reservation, and selection by DemoAnalysisAdapter.
Unsupported new DEMO launches return 409 `DEMO_UNSUPPORTED_INPUT` without an
operation or key; existing saved terminal replays retain their earlier behavior.
This is an intentional API behavior change: earlier unsupported DEMO launches
reserved an operation and returned a stored failed-analysis result (201). New
unsupported launches are rejected before reservation. It is not a claim that
the entire earlier API behavior is unchanged; old stored responses/replay remain
untouched. The authoritative matcher and absence of REAL-to-DEMO fallback remain.
REAL is not limited to fixtures and has no DEMO fallback. Correcting unsupported
DEMO values still supersedes old materials at commit.

Launch availability is advisory for the configured active product: it combines
version, supersededness, lifecycle, RUNNING mutex, existing success, capability and
read-only REAL budget availability. It does not promise a reservation; launch
checks run again under application/budget locks. An expired RUNNING row stays
visible until a separate command performs ordinary recovery. Large texts belong
in the POST body, never query strings.

The TASK-021 entrepreneur UI consumes live context and eligibility, edits facts
against the selected base, previews current DEMO intent, and confirms corrections
without automatically launching analysis. The prepared TASK-019 fixture is
unchanged. A complete new correction teaching scenario belongs to TASK-023;
manager workspace redesign belongs to TASK-022.
