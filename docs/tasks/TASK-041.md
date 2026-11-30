# TASK-041 — Database backup, restore, and schema upgrade

**Owner-approved and ready on 2026-11-30.** Size M, medium risk.
Branch `task/041-database-recovery`, based on `origin/main` at
`324bbc6c95d159bf0690da2e20adff09d9fea4d0`. Carry the TASK-039 and
S12-DIALOGUE-RULE closeout records in this branch.

## Goal and executor assignment

Show that a saved copy can restore application data and that a real schema
upgrade preserves the history of a loan application. Deliver one documented
procedure and one reproducible rehearsal.

1. Select a previously published application version with at least one
   real Flyway migration pending relative to the current version. Record both
   exact revisions, PostgreSQL and Flyway schema versions, and the isolated
   environment identifiers. Seed one fictional control application with
   saved history, an analysis and a manager action using the DEMO path.
2. Take a backup and restore it to a distinct, empty PostgreSQL volume.
   Check the recovered control application against the source before
   updating. Start the current application against the restored database and
   confirm that Flyway actually applies the pending migration or migrations.
   Compare the control application, history, saved analysis and manager
   action against the pre-upgrade baseline after migration. Record the
   comparison and any deviations.
3. Document backup, restore and schema upgrade with exact commands and
   expected checks. Include returning to the previous application version
   on a database restored from the pre-upgrade backup.
4. Run the repository's applicable mandatory offline checks. Record exact
   SHA, commands, actual results, versions and evidence locations in the
   Executor report. Hand off the exact SHA, results or log references and
   report path together. The primary review covers the procedure and saved
   rehearsal evidence. No external scope review or package is planned because
   the scope is one procedure and one rehearsal with no application changes.

## Constraints and exclusions

- Use a dedicated Compose project, port and isolated volumes. Preserve DEMO
  on port 8092, project `bla-task023` and its volume, and preserve the pilot
  on 8093, including its data and UNKNOWN reserve. Use fictional data only.
  No paid AI calls. Store the backup and detailed logs outside Git.
- Excluded: PostgreSQL major-version upgrades, scheduling or remote backup
  storage, application code changes, technical debt (including N+1 reads and
  the interface palette), and final demonstration preparation.

## Executor report

Pending.

## Review and architect decision

Pending.
