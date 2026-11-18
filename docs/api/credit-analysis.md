# Credit analysis — TASK-017 SPEC-REVISION 2

## Result and responsibility

The entrepreneur receives saved fictional loan terms, a Java-calculated monthly repayment schedule, and a Russian preliminary AI report on one immutable confirmation and application version. This is not a bank decision. Information is not externally verified. Manager actions, queue, UI and authentication are outside TASK-017.

The LLM interprets facts and the saved plan. Java validates evidence bindings, output structure, arithmetic, states and accounting. There is no Java score, DSCR, automatic rejection threshold, annual-to-monthly fact conversion or inferred currency conversion. Confirmed financial values override original businessDescription and evidence quotes. Rejected proposal candidates, dialogue, provider history and old reports are not sent to the model. Confirmation output supports 17 candidates/fact, 68 total including USER_EDIT; analysis does not truncate them.

## Product and calculation

GET `/api/loan-product` returns active LoanTerms without AI, recovery or database writes. LoanTerms fields: productVersion, calculationVersion, currency, annualRatePercent, repaymentType, paymentFrequency, minAmount/maxAmount, minTermMonths/maxTermMonths.

Default version `working-capital-demo-v1`: nominal annual demo rate 18.00%, RUB, ANNUITY/MONTHLY, amounts 300000–5000000, terms 6–36 months, no fees or grace period. Calculation version `annuity-monthly-v1`. Configuration `loan.product.version` and `loan.product.annual-rate-percent` (Spring environment equivalents `LOAN_PRODUCT_VERSION`, `LOAN_PRODUCT_ANNUAL_RATE_PERCENT`) changes the configured product; rate changes require a new version. Currency/type/frequency/calculation are validated supported constants. Amount/term bounds are shared Java policy and fixed API/DB contracts. Expanding those bounds requires coordinated policy/API/migration changes, not just configuration. Changing the algorithm also requires a new calculationVersion and productVersion with corresponding supported implementation.

After migrations and before accepting business requests, registration inserts immutable `loan_product_versions`. Concurrent identical registration is idempotent; the same version with different terms fails startup and never overwrites history. No hot reload or administrative product catalog. Legacy migration tests explicitly replace the startup registration hook while running on V4–V7, where its table does not exist.

Monthly fraction `r = annualRatePercent / 100 / 12` (18% => 0.015). With DECIMAL128 intermediates, `q=(1+r)^n`, `A=principal*r*q/(q-1)`. Zero rate uses principal/n; negative rate fails. No double/float/Math.pow. Regular A is rounded to kopecks HALF_UP. Monthly interest is openingPrincipal*r rounded HALF_UP. Before the last period principalPart=regularPayment-interest. The last principalPart pays the entire remainder, and lastPayment=principalPart+interest. Closing balance is exactly 0.00. Totals sum actual rounded schedule rows. API budget accounting separately retains CEILING to six decimal places; source financial facts are never rounded by this calculator.

The schedule contains period, openingPrincipal, payment, interest, principalPart, closingPrincipal. There is no disbursement date, invented calendar date or daily interest. The first payment is at the end of the first monthly period. RepaymentPlan includes monthlyRate, regularPayment, lastPayment, totalInterest, totalRepayment, schedule.

Control example: 600000.00 / 12 / 18.00% => regularPayment 55008.00, lastPayment 55007.96, totalInterest 60095.96, totalRepayment 660095.96.

## API and durable identity

POST `/api/applications/{id}/analyses` requires a single canonical UUID Idempotency-Key and exactly:

```json
{"expectedDataVersion":1,"confirmationId":"11111111-1111-4111-8111-111111111111","expectedProductVersion":"working-capital-demo-v1"}
```

No client rates or plan. Version is positive int32. Product identifier is exact case-sensitive 1..64 ASCII `[A-Za-z0-9._-]`, with no trimming. Unknown/duplicate fields, coercion and malformed UUID fail INVALID_REQUEST; range/identifier violations fail VALIDATION_FAILED before replay recognition. Key namespace is application+CREDIT_ANALYSIS+UUID. All three normalized fields identify a request. A changed valid body on the same key conflicts.

Completed matching replay precedes live product/application/state/budget checks and returns exact saved 201/Location/body. A matching RUNNING request returns 202 and the same Location. New work requires DRAFT/IDLE, current application version matching confirmation, active productVersion, no shared RUNNING AI operation and no SUCCEEDED analysis for confirmationId/productVersion. FAILED permits another key. A new product version permits analysis of the same still-current confirmation. A historical confirmation cannot start new work (DATA_VERSION_CONFLICT). Content-changing PUT preserves old results as history; no-op PUT leaves readiness intact.

After reservation, provider/validation/timeouts become saved 201 FAILED outcomes with report=null, not a credit verdict. Location: `/api/applications/{id}/analyses/{operationId}`. GET this URI reads one scoped operation; GET the collection returns complete history ordered createdAt/operationId. Both are read-only, do not recover, call AI, consult current product for old results, or recalculate plans. AnalysisOperation always includes loanTerms and repaymentPlan, including RUNNING/FAILED.

Errors use the existing envelope: 400 INVALID_REQUEST/VALIDATION_FAILED; 404 APPLICATION_NOT_FOUND/FACT_CONFIRMATION_NOT_FOUND/ANALYSIS_NOT_FOUND; 409 DATA_VERSION_CONFLICT/PRODUCT_VERSION_CONFLICT/INVALID_APPLICATION_STATE/OPERATION_IN_PROGRESS/IDEMPOTENCY_KEY_CONFLICT/ANALYSIS_ALREADY_COMPLETED/AI_BUDGET_EXCEEDED; 415 UNSUPPORTED_MEDIA_TYPE; safe 500 INTERNAL_ERROR.

## Report validation

Required report fields: verdict, summary (nonblank <=1500 UTF-16), rationale (<=2000), positiveFactors/riskFactors/contradictions/missingInformation (each 0..8 Finding), stopFactors (0..2 unique kinds), limitations (1..5 nonblank strings <=512). Finding is text (<=768) and inputRefs. Stop factor is kind, text (<=1000), inputRefs. Original Unicode is validated without correction: no NUL or unpaired surrogates, no silent trimming/truncation. Every reference list has 1..13 unique enum members:

- `/application/businessName`, `/application/industry`, `/application/businessAgeMonths`, `/application/requestedAmount`, `/application/termMonths`, `/application/loanPurpose`, `/application/businessDescription`;
- `/confirmation/facts/monthlyRevenue`, `/confirmation/facts/operatingExpenses`, `/confirmation/facts/existingObligationPayments`, `/confirmation/facts/repaymentSource`;
- `/loanTerms`, `/repaymentPlan`.

NOT_RECOMMENDED needs a confirmed stop factor; other verdicts have none. RECOMMEND_FOR_REVIEW has no UNKNOWN/CONFLICT, missingInformation or contradictions. INSUFFICIENT_INFORMATION has at least one gap or contradiction. Each UNKNOWN fact must be referenced in missingInformation; each CONFLICT in contradictions, including negative reports with other gaps. NONE differs from unknown and explicit zero.

Only PERSONAL_CONSUMER_PURPOSE and EXTREME_DISPROPORTIONALITY are stop kinds. The former must reference loanPurpose and describe an explicit personal consumer purpose. The latter must reference requestedAmount, monthlyRevenue, repaymentSource, loanTerms and repaymentPlan; revenue is KNOWN and repayment source KNOWN or NONE. Unknown repayment source cannot establish absence; known additional sources cannot be ignored. There is no numeric rejection threshold. Age <3 months alone never rejects, 3..<6 is caution, >=6 does not guarantee approval. Five-round exhaustion and incompleteness are not stop factors.

Provider wire is exactly `{capacityExceeded,report}`. True capacity requires null report and is saved INVALID_RESPONSE. False requires a complete valid report. Incomplete/malformed/extra/duplicate/oversized output fails INVALID_RESPONSE, with no partial report or substituted verdict. Limitations must explain preliminary nature and no external verification; instructions require these meanings, while the Java validator proves structure and bindings, not the truth of Russian prose.

## Operation and cost

V8 extends ai_extractions with CREDIT_ANALYSIS, confirmation/version FK, product_version FK, repayment_plan and typed analysis_result. Analysis attempt_id/expected_round are null. All new fields are null for older purposes. Reservation and plan identity cannot change on finalization; terminal history and saved replay are immutable. Old V1–V7 are unchanged.

Application lock → budget lock → operation update. Reservation commits exact input bindings, product and calculated plan before provider execution outside locks/transactions. Finalization checks identity/status/version and PostgreSQL deadline. Expiry is 60 seconds; preflight recovery commits separately before new business rejection. Three action attempts bound phase races. Explicit analysis recovery is routed through the existing shared recovery entry, without treating analysis as fact dialogue. Late completion returns its original terminal outcome and cannot clear another RUNNING operation.

Pinned assumptions: gpt-5.4-mini-2026-03-17, SDK 4.101.0, Responses strict, store=false, reasoning none, no tools/streaming/history, SDK retries=0, at most two accounted sends, 12s per send/25s operation. Analysis instructions/schema v1, max_output_tokens=32768. Actual SDK request <=1 MiB, HTTP response <=2 MiB, decoded JSON <=65536 UTF-16. Bounds apply to analysis and dialogue formats; older monthly/source-only limits remain unchanged.

REAL reserves 0.894912 USD: `2*(400000*0.75+32768*4.50)/1000000`. These are pinned assumptions, not current price verification or expected cost. Global durable budget remains $5. No full reserve => no new key/operation. Proven sends=0 settles zero; one send with valid complete usage settles at pinned rates, CEILING six places. Two sends or uncertain/invalid usage retains UNKNOWN and full reserve. Recovery never frees UNKNOWN. No loopback request does not prove zero sends.
**TASK-024 (per-send accounting, supersedes the "two sends stay UNKNOWN" sentence above for new operations).** Each possible send is recorded per operation in `ai_provider_sends` before it happens. The operation settles only when every recorded send has complete, nonnegative, in-bound usage (input <= 400000, output <= 32768) and the summed cost is within the reservation; the total is rounded up to six places, so two sends with complete usage settle at the sum. Any send without usage, with partial/malformed/out-of-bound counts, or with an unestablished outcome (network failure, timeout, crash, expiry) keeps the whole reserve `UNKNOWN`. Zero settles only when the adapter proves failure before any possible send and the ledger is empty. The response shape (`metadata.sends`, token counts, `cost`) is unchanged; `metadata` tokens are now the sum over all sends and are null unless every send is complete. Historical rows are not reinterpreted.

DEMO has eight explicit prepared application/canonical-fact combinations in `credit-analysis-demo-v1.json` (complete, young, attention, personal, disproportionate, incomplete, task019-dialogue-edited, task021-bakery-reviewed). The last case was explicitly authorized for TASK-021-USER-FIX-1 and matches the existing bakery application plus unedited 900000/600000/KNOWN 50000/«бизнес» facts. No earlier case or matcher rule changed. Selectors require exact seven fields, canonical fact states/values/periods/conflict descriptions and terms; UUID/time and evidence quotes do not select a verdict. The saved plan is still computed by Java. Unsupported combinations produce technical DEMO_UNSUPPORTED_INPUT, never generalized Java scoring. REAL has no fallback.

A current-version SUCCEEDED report of any of three verdicts marks preliminary analysis complete; RUNNING/FAILED do not. All history remains discoverable. A future default single report uses latest successful completedAt/operationId with explicit confirmationId/dataVersion; no manager state or mutable verdict copy is added now.
