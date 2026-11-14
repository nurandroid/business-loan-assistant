# TASK-010 — Business facts and clarification dialogue contract

## Scope and baseline

Documentation only, based on clean `main` at `96ea9676d988e8d4cdc4c52169b335344ce35cef`, in `task/010-business-facts-dialog-contract`. No application code, migration, dependency, paid call, analysis, manager workflow or historic task report was changed. [The API contract](../api/business-facts-dialog.md) and [OpenAPI](../api/openapi.yaml) are the normative design artifacts. Existing POST/PUT/GET and `MONTHLY_REVENUE_EXTRACTION` retain their implemented behavior.

## Decisions

- Extract only the required revenue, operating expense, current-obligation payment and repayment-source facts. Preserve exact RUB amounts, stated periods, candidate quotes and explicit unknown/zero/none/conflict states. Never infer monthly values from annual figures or outstanding debt from payments.
- Keep a draft `dataVersion`, a fact attempt, a question/answer round and a confirmed fact snapshot separate. A model result proposes; a user edits and confirms. The confirmed immutable snapshot is the future analysis input, including any explicit gaps.
- Count a round only on the first durable answer to a published question. Network or provider retries consume none. The fifth answer remains COLLECTING until successful processing prepares the editable summary, with no sixth question. Every new attempt on a changed draft version has its own limit.
- Use an explicit `advance` action for model work. Attempt creation and answer acceptance commit independently of provider work. A failed advance is retryable under a new key. Reuse the existing operation lifetime, recovery, conditional late-result guard, durable budget and conservative unknown-cost accounting.
- Extend AI purpose/result by a discriminated new variant, retaining the old monthly endpoint, keys and saved rows. Migration is additive; new schema and instruction versions are pinned per operation. The existing monthly reserve remains unchanged.

## Planned implementation slices

1. Add additive attempt, candidate, answer and confirmation tables with immutable version references, scoped keys and constraints. Test V4 upgrade and old operation replay first.
2. Implement strict fact schemas, server provenance/amount validation, and versioned DEMO fixtures. Test unknown/zero/none/conflict and injection text without a provider.
3. Add attempt create/read and answer acceptance with row-lock serialization and round cap. Test same-key and parallel answers, stale question/version and fifth-answer boundary.
4. Add `advance` through existing AI persistence, REAL budget reserve and timeout/recovery. Test expiry, late completion, insufficient budget, bounded sends and no hidden round count.
5. Add summary edits and immutable confirmation/read. Test draft edits, supersession, historical confirmations and replay after restart. Only then connect a later analysis task to the confirmation ID.

## Future acceptance checks

The implementation suite must cover complete and incomplete facts; known zero, unknown and confirmed no obligations; conflicting quotes; user corrections; same-key replay; parallel different-key answers; stale draft version/question/model result; fifth answer and forbidden sixth question; technical failure and expiry; budget rejection without key retention; and instructions embedded in source text or an answer. Assert the draft and previous confirmations never change from model output, no technical failure becomes an adverse verdict, and no real API call runs in CI. Re-run manual semantic scenarios after instruction/schema/model changes, with agreed outcomes recorded before any paid test.

## Documentation checks

The project Docker validator reports OpenAPI 3.1 structure and 86 Schema Objects valid; its 10 self-tests pass. Both `BusinessFacts` examples validate with the same JSON Schema engine. Local Markdown links and `git diff --check` pass. Java build and Compose are unnecessary for this documentation-only change. The old HTTP capture validator remains applicable to the implemented endpoints; new endpoints require fresh captures once implemented.

## Учебный итог для владельца проекта

Спроектированы четыре базовых бизнес-факта, их доказательная история, пять раундов уточнения и отдельное подтверждение. Это позволяет не принять догадку модели за данные предпринимателя. Например, при фразе «выручка 900000 рублей в месяц, расходы 600000» система предложит две суммы с цитатами, спросит об обязательствах и источнике погашения, затем покажет редактируемую сводку. После подтверждения анализ получит неизменяемый снимок; неизвестный источник останется неизвестным, а не нулём или отказом. На собеседовании можно объяснить, почему идемпотентный повтор ответа и поздний результат модели должны проверяться против версии, вопроса и состояния до изменения счётчика раундов.

## TASK-010-FIX-1

Base: clean `611a859c0d72c31fed944e6073b275cd2c9c9fc3` on the requested branch. The full TASK-010-REVIEW-END report was supplied and read as chat text; it has no separate repository file. Its P1 fifth-answer defect and P2 conflict/history defects are addressed using the owner's TASK-010-FIX-1 architectural decisions. All routes remain planned, not implemented.

1. `completedRounds` records accepted answers; `processedRounds` records the contiguous prefix incorporated by guarded successful advance. Every answer leaves COLLECTING, including answer five. Advance at five only updates facts and summary. Failures/expiry retain the answer and counters; pending answers block confirmation with DIALOG_STATE_CONFLICT. New-key retry reuses the existing operation/budget guarantees. The 900000→700000 correction scenario preserves provenance, earlier claims and protected user edits.
2. Monetary/text facts require nullable `conflictDescription`: CONFLICT requires nonblank description and at least two unique candidates; other states require null. Schema enforces structure/provenance fields; server validates genuine semantic differences, source ownership, quote membership and preserved corrections. The confirmation embeds this same schema.
3. Attempt GET exposes ordered dialogue and all operations/results/errors. Current question/lastOperation duplicates are removed. Collection GET lists current and previous attempts, enabling a new client to recover the history without retained IDs. Reads never call the model or count rounds; existing records supply the arrays without a new event store. Expiry recovery is performed by advance preflight, not history reads.

Joint future tests explicitly cover answer persistence → failure → retry, fifth correction → failure/expiry → retry → confirmation without question six, premature confirmation rejection, client reload using only documented reads, and valid/invalid conflicts carried into confirmation.

### Verification commands and results

`docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator --self-test`: 10 tests PASS; OpenAPI 3.1 and 89 Schema Objects VALID. Uses the existing project image and validator, no provider calls.

[Schema examples and targeted vectors](../api/business-facts-dialog-examples.json): 25 cases PASS, including both original examples updated for the new required field, monetary/text valid conflicts, missing/null/blank descriptions, zero/one/duplicate candidates, missing provenance, missing answer round, non-conflict description rejection, and a confirmed conflict. The vectors specify expected validity; these are documentation fixtures, not HTTP captures. Reproduce with:

```powershell
docker run --rm --entrypoint python -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator -c "import sys,json; sys.path.insert(0,'/validator'); from pathlib import Path; from validate import load_spec,exact_numbers; from jsonschema import Draft202012Validator; s=load_spec(Path('docs/api/openapi.yaml')); cases=json.loads(Path('docs/api/business-facts-dialog-examples.json').read_text(encoding='utf-8')); check=lambda c: Draft202012Validator(exact_numbers({'\u0024ref':'#/components/schemas/'+c['schema'],'components':s['components']}),format_checker=Draft202012Validator.FORMAT_CHECKER).is_valid(c['value']) == c['valid']; assert all(check(c) for c in cases); print(len(cases),'cases PASS')"
```

Local Markdown targets in the changed documents are checked by resolving relative links against their containing directories. `git diff --check` and staged `git diff --cached --check` pass. No historical HTTP captures were replayed or described as fresh. Java, Compose and paid requests were not run. A separate fixing commit preserves the base history; repeat independent review and architect acceptance remain required before merge/publication.

Учебный итог исправления: сохранение ответа надёжно фиксирует слова пользователя и засчитывает раунд; обработка учитывает эти слова в предложенных фактах и может потребовать технического повтора; подтверждение означает осознанное принятие уже актуальной сводки. Поэтому сохранённый пятый ответ ещё не разрешает подтвердить старую выручку.
