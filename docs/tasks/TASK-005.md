# TASK-005 — Draft Versioning Contract

## Scope and baseline

Documentation and OpenAPI only. Base `main`:
`93bba0a19edeb889c80677e68ae0fd48f1731689`. Branch:
`task/005-draft-versioning-contract`. TASK-004 POST creation and current-draft
GET are implemented; the two endpoints specified here are planned only. No
application code, SQL migration, or dependency is part of this task.

## Decisions recorded

- Keep application IDs stable; create immutable snapshots of the seven
  normalized input fields, beginning at version 1. Content changes advance
  sequentially, no-ops do not, and `createdAt` remains unchanged.
- Allow edits only in DRAFT / IDLE. PUT is full replacement, uses an expected
  version, and reuses TASK-004 field normalization and validation.
- Recognize completed PUT retries before checking expected version; replay the
  saved response. New stale requests conflict without reserving a key, even on
  a no-op. Scope keys by application and PUT operation. Keep state/snapshot/
  operation result atomic and durable with bounded lock waits.
- Read one explicit historical version; do not add a version-list endpoint.
- Require a future migration to backfill all existing TASK-004 applications as
  version 1 and preserve their original POST retry results. Existing migrations
  remain immutable. SQL details are deferred to implementation.
- Update the acceptance workflow with the user's standing authorization to
  merge and publish only after independent review and architect acceptance.
  This task remains unaccepted and is not to be merged or published by its
  executor.

## Deliverables

- [Versioning contract](../api/application-versioning.md).
- Planned PUT and explicit-version GET paths and schemas in
  [OpenAPI](../api/openapi.yaml).
- Updated [architecture](../architecture.md), [decisions](../decisions.md),
  [project status](../project-status.md), [initial draft contract](../api/application-draft.md),
  and [README](../../README.md).

## Future implementation verification plan

Read the versioning contract for the complete plan. Required scenarios include
editing and historical reads, no-op, stale expected version, competing keys,
completed PUT replay after later edits, POST replay after editing, key conflict,
rollback/failure, restart, and upgrade of a database with TASK-004 records.

## Executor checks

Base SHA: `93bba0a19edeb889c80677e68ae0fd48f1731689`. The initial working tree
was clean and the branch was created from the expected `main`. Final executor
commit SHA is recorded in the task handoff after commit.

| Check | Result |
| --- | --- |
| Local Markdown links in README and docs | Passed; all local targets resolve |
| OpenAPI 3.1 structure, references and schema roots | `docker run --rm -v "${PWD}:/workspace:ro" loan-assistant-openapi-validator` — VALID, 30 Schema Objects |
| HTTP response sampling | Not run; the two new endpoints are planned and not implemented |
| `git diff --check` | Passed |
| Application build/tests | Not run; documentation-only task |

Cross-document review confirms the seven POST field rules are reused without
new business constraints; POST creation remains version 1, and its replay
semantics are explicitly preserved. OpenAPI distinguishes planned endpoints
from implemented POST/current GET and admits all positive int32 snapshot
versions in the shared response shape. HTTP examples remain aligned with the
existing response envelope. No unresolved contract questions were found.

Changed files: README.md; docs/api/application-draft.md;
docs/api/application-versioning.md; docs/api/openapi.yaml;
docs/architecture.md; docs/decisions.md; docs/project-status.md;
docs/tasks/TASK-005.md.

The task is complete for independent review only. Architect acceptance is
pending. The executor does not merge or publish this unaccepted task.

## Review correction — TASK-005-FIX-1

The follow-up on the reviewed commit clarifies that expectedDataVersion is
parsed as a JSON integer value before its int32 range is checked. Out-of-range
integer values, including int32 overflow, are `VALIDATION_FAILED` on that
field; malformed JSON and a wrong field type remain `INVALID_REQUEST`. Existing
TASK-004 field behavior is unchanged. The implementation plan now covers
`0`, `-1`, `1`, `2147483647` and `2147483648`, separating range acceptance from
the later stale-version outcome. It also covers replay of a completed no-op
after a later edit.

FIX-1 checks: `git diff --check` passed. The existing isolated OpenAPI validator
reported `OpenAPI 3.1 structure and 30 Schema Objects: VALID` without HTTP
response sampling. Application build and tests were not run. This correction
changes only this contract, OpenAPI and task record; it is not merged or
published. Its commit SHA is reported in the executor handoff.
