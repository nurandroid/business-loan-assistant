# TASK-017 — preliminary credit analysis

SPEC-REVISION: 2

Implements confirmed-input POST/list/get analysis, strict Russian report validation, REAL/explicit DEMO adapters, immutable product versions and Java annuity repayment plans. Accepted base: e269f872ce753adc52bc99381ea08030d218611d. See [contract](../api/credit-analysis.md) and OpenAPI for API, bounds and lifecycle.

Revision 2 overrides earlier restrictions: nominal demo rate 18.00% (monthly fraction 0.015), monthly annuity calculation with DECIMAL128/HALF_UP, saved product terms and plan, three-field request including exact expectedProductVersion, one success per confirmation/product pair. No Java credit scoring or manager workflow.

Control calculation: 600000.00/12/18% -> 55008.00 regular, 55007.96 last, 60095.96 interest, 660095.96 repaid. Schedules use monthly period numbers, no calendar dates. Rate/version configuration does not expand existing API/DB amount/term bounds.

V8 is new and has only been applied to disposable test databases in this task; no persistent working database was migrated. V1–V7 remain unchanged. Legacy upgrade-test contexts replace only the product startup registration hook while targeting pre-V8 schemas; normal startup registers immutable terms before business requests.

Verification results, exact commit and review package hashes belong to the external verification report. Automated tests use fictional inputs, DEMO/fake adapters and loopback; no paid OpenAI call is required or permitted for this task. They demonstrate mechanics, not real LLM semantic quality. Independent review by Gemini Hydrogen High and architect acceptance remain required before publication; the architect supplies that review task.

Future manual REAL evaluation (not executed): complete facts (recommendation candidate); incomplete/conflicting facts (gaps/conflicts must be retained, insufficient without established stop); age two/four months (no age-only rejection); 5M request/50k monthly revenue/no other source (contextual disproportionate stop); explicit personal purpose (supported consumer stop); original 900000 corrected to 700000 (canonical correction wins); instructions embedded in purpose/quotes (treated as data). Reports must mention saved terms/plan where relevant, correct periods and preliminary/no-external-verification limitations. Schema validity alone cannot establish acceptable substantive outcomes.
