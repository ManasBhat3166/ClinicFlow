# ClinicFlow / MediQueue — local clinic operations

This is a single-computer demonstration and pilot preparation guide, not a production security certification. Keep all real patient information off public demos. Use synthetic patients and accounts for initial tests.

## Daily start (Windows)

From the ClinicFlow repository, after installing and applying migrations 004, 005, 006 and 007 to the intended local database:

```powershell
cd D:\Projects\ClinicFlow
powershell -NoProfile -ExecutionPolicy Bypass -File .\ops\Start-LocalBackend.ps1
```

Enter your PostgreSQL password when asked. PostgreSQL must already be running locally. The script uses port 5432, database clinic_db, and the existing Spring Boot/Maven project, binds the backend to 127.0.0.1, limits JVM heaps, disables automatic Hibernate schema changes and SQL logging, and creates a fresh random in-memory JWT secret each time. A restart requires users to sign in again. No credentials are written to a file or supplied on the command line. Process environment variables are restored on exit. The password still exists in process memory during the run; protect the workstation.

Open a second PowerShell window:

```powershell
cd D:\Projects\ClinicFlow\frontend
npm run dev -- --host 127.0.0.1
```

Open the displayed localhost URL (normally http://localhost:5173). This is a developer server for a local demo, not a production deployment. Stop each terminal with Ctrl+C when finished. Ensure another backend is not still running on port 8080.

The default CORS allowlist is only the loopback frontend ports 5173/4173. A previous hosted frontend will not connect by default. A separately reviewed deployment can set APP_CORS_ALLOWED_ORIGINS to explicitly approved HTTPS origin(s), separated by commas, never a wildcard. For multi-computer use, arrange a private network, TLS, firewall, dedicated database account with least privileges, an appropriate persistent secret and a production frontend served over HTTPS; do not simply bind the local demo script to all interfaces.

## Change staff access

Sign in as the clinic owner, then open Staff & access. Use a separate account for every worker. Create a receptionist, use the mobile number and that clinic's existing ID to sign in as the new receptionist, and verify their permissions. Staff password creation/reset and owner password change require at least 15 characters, at most 72 UTF-8 bytes, and the current owner password. Passphrases work well. Existing account passwords still work; the previous doctor creation screen retains its existing password validation. Prefer equally strong unique passwords there, and review that older creation path before real use. Owner credentials are not shared with staff. Never display or send passwords in logs, screenshots, chat, or email.

Deactivate a receptionist instead of deleting records. Deactivation and password reset revoke their existing tokens on their next protected API request; reactivation does not revive old tokens. Doctor activation/deactivation remains on Doctors, so the linked user and doctor records stay consistent. Doctor passwords can be reset in Staff & access. An owner can change their own password, which requires their old password and signs them out. There is no unauthenticated recovery endpoint, and no owner-to-owner reset here. If an owner is locked out, use an authorized, supervised database-administrator recovery procedure after identity verification.

Recent account activity is limited to the 50 newest changes through the Staff module. It is not a comprehensive system audit or tamper-proof ledger. Existing doctor edits are not added to that log. Retain and protect database backups.

## Back up to D: (not C:)

Run after closing the clinic for the day and before any update. Keep PostgreSQL running.

```powershell
cd D:\Projects\ClinicFlow
powershell -NoProfile -ExecutionPolicy Bypass -File .\ops\Backup-ClinicFlow.ps1
```

The script writes a dated, uniquely named PostgreSQL custom archive and SHA256 sidecar into D:\ClinicFlow-Backups. D: must exist. It does not fall back to C:, does not delete prior backups, and never writes a dump to the Git repo. Enter the PostgreSQL password when prompted. Check the printed full file path and success message. An archive listing and checksum detect some corruption but are not a full restore verification.

The archive includes the whole database (patients, credentials as stored hashes, visits, prescriptions, invoices, etc.). Do not upload it to GitHub, cloud chat, or any public service. Restrict folder permissions to authorized operators; use drive encryption and keep another encrypted copy on separate protected storage. D: can be a partition of the same physical drive and is not protection from drive failure. The backup is not itself encrypted by pg_dump. The database archive does not contain PostgreSQL cluster-wide roles or secrets, deployment configuration, or source code. Inventory those separately and keep them securely. Record dates, verify and rehearse restores, agree on retention with the clinic, and never delete the only working backup.

## Restore rehearsal: separate database only

First run the backup script successfully. In PowerShell:

```powershell
$latest = Get-ChildItem -LiteralPath 'D:\ClinicFlow-Backups' -Filter 'clinic_db-*.backup' -File | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if ($null -eq $latest) { throw 'No completed backup found.' }
powershell -NoProfile -ExecutionPolicy Bypass -File .\ops\Test-ClinicFlowRestore.ps1 -BackupFile $latest.FullName
```

Read the new disposable database name and free-space warning; type RESTORE only when ready. The script validates the checksum, creates a unique clinicflow_restore_* database, uses pg_restore with exit-on-error and a single restore transaction, and prints core table counts. It never drops or overwrites clinic_db. The new database is stored in PostgreSQL's server-side data directory, possibly on C:, regardless of where the archive lives. Verify there is room before creating it. A failed or successful test database remains for manual inspection; its private data must be protected and it should be explicitly removed by an authorized administrator after checking the exact generated name. Never restore a backup directly over operational records as a test.

For a deeper drill, stop the original demo backend and start Start-LocalBackend.ps1 -Database <exact generated disposable name> on a restored Phase 8 archive. Verify login, patient history, appointments, prescriptions, billing and reports; do not change real records. Before restoring a Phase 7 archive with the Phase 8 app, apply migration 007 to that disposable copy. A count check alone cannot prove all functionality.

## Before a clinic pilot with real data

- Confirm clinic permission, privacy requirements and secure operating arrangements; review with a qualified operator and the clinic.
- Use supported software, separate named accounts, least-privilege database access, workstation locking, endpoint updates, and encrypted backups.
- Review the remaining security limitations: localStorage bearer tokens, no added login rate limiting/MFA, no complete clinical audit trail, no production TLS or hospital IT deployment, limited password policy on the older doctor creation path, and no independently tested disaster recovery.
- Complete full Spring Boot integration tests, live user tests, clinic isolation/authorization checks, backup restore rehearsal, load and reliability tests, and clinical/user acceptance on synthetic data. Any real clinical/patient use needs appropriate operational, security, and privacy review.
- If switching off the system for an update, capture a verified backup and a known-good source commit first; keep a rollback plan. Do not re-run a migration that has already been applied.
