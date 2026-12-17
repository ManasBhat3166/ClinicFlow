# MediQueue | Local installation and delivery guide

## What this release is

A traditional single-host Windows application: one executable Spring Boot jar serves both the built React frontend and protected APIs. PostgreSQL stays local. No separate Vite process, Node, Maven or Git is needed on the destination machine once the developer has built this release. Java 21 and PostgreSQL 17+ with command-line tools are required. There is no new Phase 9 database migration for an existing fully migrated Phase 8 database.

The release builder creates a uniquely dated folder in **D:\ClinicFlow-Releases**. The folder contains app.jar, web/index.html and hashed assets, schema-only installation SQL, startup/setup/check/backup/restore scripts, this guide, user manual and SHA256 manifest. It deliberately does not package the developer's local application.properties, .env, credentials, Git history, test outputs, node_modules or clinical database contents. It does not bundle Java/PostgreSQL installers. Install supported runtimes separately through approved sources.

## Developer: create the distributable folder

After Phase 9 source tests pass, stop the old dev backend/frontend and run from the repository:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\ops\Build-MediQueueRelease.ps1
```

If frontend dependencies are not installed, use npm ci (when a lockfile is present), or npm install, before building. The script builds frontend for same-origin /api, copies only the generated index/asset folder, builds the backend from a Java-only staging directory on D: (no developer configuration resources), and writes a separate release. Maven and npm caches can still reside on C:; this is not a full relocation of developer tools. The build skips duplicate tests; complete tests independently before creating a deliverable. It records the current Git HEAD and whether there are uncommitted changes, not a signed provenance record.

Verify the printed release folder and inspect BUILD-INFO.txt. You can zip that folder for another machine, excluding any locally added credentials or backups. SHA256SUMS.txt is a basic integrity inventory, not a signature. Copy the complete folder intact to D: or another approved local storage location. Do not run scripts from inside a ZIP.

## Destination: new, clean local installation

1. Install Java 21 and PostgreSQL 17+ (the base schema was exported with PostgreSQL 17) using supported trusted installers. Ensure java, psql, createdb, pg_dump and pg_restore are available on PATH, the PostgreSQL service is running on localhost port 5432, and you have authorized local DBA credentials. Do not turn off database authentication or firewall controls.
2. Open the extracted release in a normal Windows terminal, then run:

```powershell
.\Initialize-ClinicDatabase.cmd
```

Choose **demo** for the synthetic demonstration or **clinic** for a blank profile with one owner. Type INITIALIZE only after checking the printed new database name. This always creates a unique mediqueue_demo_* or mediqueue_clinic_* database; it never touches clinic_db or preexisting databases. It applies the base schema and four existing migrations, then the offline Java initializer prompts for owner credentials (and demo doctor/reception credentials in demo mode). The selected application passwords must have at least 15 characters and <=72 UTF-8 bytes. Strong unique passwords are required; don't reuse the local DBA password.

The database setup separately creates a restricted PostgreSQL app role, asks you to set its database password using psql's password prompt, and grants only the table/sequence operations needed by existing application flows. This role is not a database owner, superuser, role creator or database creator. The role can access this database's clinic data; keep those DB credentials private and never provide them to ordinary app users. The app login and database login are different. If setup fails, a separate incomplete database/role can remain; inspect it and do not run destructive cleanup automatically. Repeating setup creates a new separate database, not a reset.

Save the printed **database name, database app username and clinic ID** privately. Only the authorized operator retains the database password; staff retain their own app passwords. Database server storage location depends on PostgreSQL configuration and may be on C:, even if every release/backup file is on D:.

3. Run **Start-MediQueue.cmd** (or the PowerShell script below). Enter the exact initialized database and app-role username/password. The service binds to 127.0.0.1 and opens the browser after health and shell readiness checks. Default port 8080. The script uses a random JWT secret in process on every restart and expiry of eight hours; users must re-login after restart. It prompts for credentials each time, not an unattended Windows service.
4. Sign in and fill Clinic Settings → Clinic profile with the clinic's approved details. Create doctor/receptionist accounts as needed. Use synthetic data for any demonstrations. The default database and JVM time zone is Asia/Kolkata; if installing in another clinic time zone, align DB/JVM/device time explicitly. The local launch script accepts -TimeZone; configure the database server consistently.

## Existing Phase 8 development database (optional)

No initializer or new SQL migration is required for a fully migrated Phase 8 clinic_db. For local **synthetic** acceptance only, stop the original backend and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-MediQueue.ps1 -Database clinic_db -DbUser postgres
```

This uses the existing developer database credentials; do not use postgres for an actual operational deployment. A qualified administrator should provision a dedicated application role for an existing real database rather than blindly changing PostgreSQL privileges. If port 8080 is in use, stop the previous process or choose -Port 8090. The built frontend uses /api, so a port change also changes the browser URL with no rebuild required.

## Acceptance checklist

While the release is running, open a second terminal in its release folder:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Check-MediQueueRelease.ps1 -ExpectedDatabase <exact database name>
```

Replace the placeholder with the database printed by setup. For custom port add -Port 8090. This script reads health, all explicit SPA deep links, assets and anonymous API responses, without login or data changes.

Then sign in as each demo role; test patient creation/search, doctor management, appointment scheduling and check-in, call next, consultation note persistence, draft/finalize/discard prescription and print/PDF, complete visit, exact bill issuance/payment/receipt, void correction, report totals/CSV, waiting-room fullscreen/polling, profile refresh and staff password/session invalidation. Try the owner-only direct routes as reception/doctor and verify their API access is denied. Restart and verify old sessions invalidate, data persists, and refreshing a deep link opens the correct view. Check mobile widths and print layout. Test with the restricted application DB role, not only postgres, because missing grants would otherwise be hidden.

## Backups and restoration

Use the included backup script to save dated database archives and SHA256 files into D:\ClinicFlow-Backups, never to the repo or C:. Choose the exact database (default clinic_db only applies to the original development database):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Backup-ClinicFlow.ps1 -Database <exact database name>
```

Use DBA credentials authorized to read the whole database. The full PostgreSQL dump excludes cluster-wide roles and database-level secrets. Record the role configuration separately in a protected admin runbook. Keep encrypted backups and another encrypted copy on a separate physical storage device. Archives contain private data and are not encrypted by pg_dump. Verify checksums and regularly rehearse a separate restore; never overwrite a live database to test. Test-ClinicFlowRestore.ps1 creates a new disposable restore database and does not restore grants/ownership. Review the backup constraints and privacy notes in CLINIC-OPERATIONS.md. The source-oriented start commands in that older guide apply to the development repo; use Start-MediQueue.cmd in the standalone release.

## Future network deployment with hospital IT (not automatically enabled)

The default release is deliberately HTTP on loopback only. Do not change SERVER_ADDRESS to 0.0.0.0, forward router ports, expose PostgreSQL or share a Vite development server. A single-host demo cannot be opened from a second phone using its localhost URL.

For multiple authorized clinic devices, ask hospital IT to design a private HTTPS endpoint, with trusted TLS certificates, restricted client network/firewall access, hostname and DNS, a same-origin reverse proxy that forwards approved app paths to the loopback service, blocked public ingress, local-only DB connectivity, protected database credentials and a supervised operational service. The proxy should restrict access to the health endpoint; review JWT expiration, browser storage, login abuse prevention, workstation policies, access logs without secrets, patching, privacy and retention, failure recovery and user acceptance. Do not permit wildcard CORS. Configure any proxy header trust only for approved proxy connections. Use a clinic-managed time zone and backup policy. A dedicated display role is not included; an authenticated staff waiting-room display should be fullscreen and not expose navigation or private screens.

This phase supplies local delivery tooling and documentation, not completed multi-device deployment, legal/compliance review, audited security or hospital certification. Existing limitations include localStorage bearer tokens, no added login abuse throttling or MFA, audit coverage limited to Staff actions, no unattended encrypted backup scheduling, and an operator-supervised rather than automatic startup. Before real care, complete qualified clinical/privacy/security review, deployment hardening, role and load testing, recovery drill and sign-off. See the official Spring Security authorization/static resource reference and PostgreSQL psql password/role documentation for further deployment integration.
- https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html
- https://docs.spring.io/spring-boot/reference/web/servlet.html
- https://www.postgresql.org/docs/current/app-psql.html
