# Crash diagnosis and case review

Vanta's crash diagnosis is deliberately deterministic and local-first. It does not use an LLM, call a hosted model, or upload crash logs.

## Runtime diagnosis

`RepairDiagnosticEngine` runs explicit, high-specificity signatures first. If those do not identify the failure, `DeterministicCrashModel` applies a small multinomial Naive Bayes classifier trained from the bundled `crash-cases.tsv` resource.

The model:
- is trained in Java from labelled, version-controlled examples;
- tokenizes exception names and qualified identifiers into their semantic components;
- returns a category, confidence, and feature evidence;
- abstains when the prediction is weak or ambiguous;
- is advisory only and cannot authorize or execute a repair.

The bundled corpus currently contains 66 synthetic, labelled examples across all 22 actionable failure categories. It is a starting dataset, not a claim of broad real-world accuracy. Add new examples only after reviewing their label and checking the case for private data.

A running Minecraft process is never terminated or marked crashed because a log line matches a diagnostic signature. Live output is collected as evidence only. Vanta runs crash classification only after the child process has terminated and `waitFor()` returns a non-zero exit code; a zero exit remains successful even if the output contains crash-like text. Failures before a child process is created remain launcher/startup errors and are not assigned a game-crash diagnosis.

## Local case collection

The queue is stored at `%AppData%/Vanta/crash-case-review/cases.json` on Windows, and under the platform-specific Vanta data directory on macOS/Linux.

Cases enter the queue automatically after a Minecraft child process exits with a non-zero code, except when the user intentionally closed the game. Users can also import a crash log manually from Experimental → Local crash-case review. Launch preparation failures that occur before a Minecraft process exists are not treated as game crashes. The repository:
- never modifies or deletes the source log;
- bounds imports to 2 MiB and stored log text to 96 KiB;
- redacts common credentials, usernames, UUIDs, email addresses, IP/MAC addresses and home-directory paths before persistence;
- groups matching sanitized reports by a normalized SHA-256 fingerprint;
- keeps up to 256 cases, evicting rejected cases before refusing new data;
- uses atomic replacement, process/thread locking, and owner-only POSIX permissions where supported;
- stores no raw source path.

Redaction is best-effort, not a guarantee of anonymity. Inspect the sanitized evidence and every export before sharing it.

## Human review and verified fixes

A proposed model category is only a suggestion. A reviewer must explicitly confirm a category or reject the case. Confirmed labels and fix notes can be corrected later; rejected cases can be reopened for another review. Confirmed cases may include a short, sanitized note describing the fix that actually resolved the failure.

When a later crash has the same sanitized fingerprint as a manually confirmed case, the confirmed category is fed back into the existing repair decision and its verified-fix references are shown in RepairView. This is exact-case evidence, not a general claim that every crash in the category has the same cause. Free-text notes remain advisory: Vanta does not execute them or assume they apply to every mod/loader version.

## Automatic repair and retry

When automatic repair on launch is enabled, Vanta builds a deterministic plan from every supported repair action in the failure report instead of stopping after the first match. Minecraft-version corrections run first. After a version change, Vanta reconciles only mods installed through its Modrinth browser: compatible tracked mods are updated and tracked mods with no compatible release are disabled using the existing `.DISABLED` handling. Untracked mod JARs are left untouched. Modrinth dependency repairs then run sequentially through the existing transactional dependency repair service. Any managed JAR replaced or excluded by repair is retained as a `.DISABLED` file (with a unique filename if needed); superseded releases are never discarded after a successful update. The graph transaction journals both sides of each quarantine move so an interrupted repair restores the original file. Duplicate actions are collapsed; contradictory Minecraft targets and conflicting version constraints for the same project are not guessed or executed.

If there is no exact Modrinth/version action, RepairCoordinator can authorize the existing InstanceRepairService managed-file rebuild for installation damage or an unclassified failure. It does not use that rebuild for known authentication, graphics, network, disk, permission, or mod-runtime failures.

When automatic repair on launch is enabled, the normal launch path scans installed mod metadata and resolves mandatory dependencies through the existing transactional Modrinth dependency service before Minecraft starts. Optional recommendations are not installed. For a runtime crash, Vanta also checks for one explicit, wildcard-version `breaks` declaration between installed mods. If exactly one declaring JAR is still verifiably Vanta-managed, Vanta asks the user whether to disable that mod and retry. Approval renames the exact JAR to `.DISABLED` and updates the managed-mod registry; the file is never deleted. Manually installed mods, version-constrained declarations the scanner cannot prove, and ambiguous conflict sets are not automatically changed.

For diagnosed mod-initialization crashes, mixin failures, explicit mod conflicts, or duplicate-mod reports, Vanta can also start the existing delta-debugging search automatically when the crash-isolation setting allows it. The search is restricted to enabled JARs whose filenames and embedded mod ID/version still match Vanta's installed-mod registry; a user-replaced JAR with a reused filename is excluded. Manually installed JARs remain enabled and untouched. Vanta tests the no-managed-mod baseline, then narrows the managed set across launches. A single verified managed candidate is also tested directly against that baseline, so instances with only one Vanta-installed mod are not excluded. For client instances, each test is considered successful after Minecraft emits its `Sound engine started` marker and remains alive for a further 20-second stability window; Vanta then closes that temporary test process and automatically advances to the next combination. This avoids requiring the user to close every successful test window. A non-zero test exit counts as a reproduced failure only when the new evidence still matches the same mod-failure family; a different or unclassified failure aborts the search and restores the original managed set. A normal exit or a verified stable client startup counts as the crash not reproducing. User-requested launcher shutdown cancels the search and restores the original managed set. When the search confirms a culprit, only the suspected managed JARs are switched off and Vanta relaunches the instance. The search journal and automatic-recovery marker make interrupted sessions resumable; the last crash fingerprint prevents the same failure from triggering an endless second search.

Each instance/failure fingerprint has a bounded budget of two automatic repair attempts per launcher session. This permits one retry after a failed repair or persistent crash without creating an endless relaunch loop. If both attempts fail, or no safe operation exists, Crash Lab's existing repair view remains available with the diagnosis, local reviewed-fix references, and manual repair/restore actions. After a repair, Vanta relaunches the instance to verify whether the failure was resolved; a successful process start is not treated as proof that the world or every mod is healthy.

## Export and CI process

The review screen has two separate, user-initiated exports:

- `vanta-reviewed-crash-cases.tsv`: confirmed log/category pairs for model training.
- `vanta-verified-crash-fixes.json`: confirmed fix notes with their sanitized case context.

Exports remain on the chosen local destination. Vanta does not submit them to GitHub or any service.

To update the bundled model corpus:
1. Export confirmed cases locally.
2. Review every case, category, and redacted field before adding it to source control.
3. Merge only approved rows into `src/main/resources/dev/itsdropper/vanta/launcher/repair/crash-cases.tsv`.
4. Add held-out examples and expected categories to the regression tests.
5. Let the crash-diagnosis workflow train the model from the updated corpus and run the full regression suite on Ubuntu, Windows, and macOS.

The local queue is never silently merged into the repository corpus. This keeps personal crash data out of CI and makes every shipped training example reviewable.

## Persistent launch history and Crash Lab

LaunchHistoryRepository stores launch preparation, process creation, running, shutdown, and terminal outcomes in the local Vanta data directory under launch-history/history.json. It also stores structured instance activity for Modrinth installs, removals and selected-version updates; Minecraft/loader metadata changes; duplication; full backups and restores; recovery points; and successful repairs.

The Crash Lab sidebar page displays these events and launch records. Selecting a failed launch compares its sanitized process evidence with the latest earlier successful launch for the same stable instance ID. It reports lines present in the failure evidence but absent from the successful run. This is a diagnostic aid, not proof that a changed line or mod caused the failure. If no earlier successful run exists, the UI says so rather than inventing a baseline.

The history store is local-only, bounded to 200 records, 48 KiB of diagnostic evidence per record, and 16 MiB total. It uses atomic writes and process/thread locking. Evidence is sanitized before persistence, including credentials, common user identifiers, network addresses, emails, home paths, and lines containing server or world-session details. Redaction is best-effort and does not establish anonymity. The store is not uploaded by Crash Lab; any separate crash-report telemetry remains governed by the launcher's existing explicit telemetry settings.
