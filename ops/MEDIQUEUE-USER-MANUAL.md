# MediQueue | Quick user manual

For a local OPD demonstration or supervised pilot preparation. This is not a replacement for a clinical professional's judgment, and real patient use requires the clinic's privacy, security and operational approval.

## Everyday use

1. On the host computer, ensure the PostgreSQL service is running. Open the provided release folder and double-click **Start-MediQueue.cmd**.
2. Enter the configured local database name, database username and protected database password (the operator, not every receptionist, handles this). The browser opens after the startup health check. Keep the terminal open.
3. Staff sign in with their assigned **clinic ID, mobile number and own password**. Each user has a separate login. A backend restart requires signing in again.
4. When finished, sign out and lock the workstation. At closing time, ensure visits and bills are correctly recorded, stop the local service, and ask the authorized operator to run the backup.

The default app address is http://127.0.0.1:8080 on the host. Do not expose this HTTP address outside the computer or install on a public server. A clinic IT administrator must approve a private HTTPS deployment for separate devices.

## Owner

- **Clinic Settings → Clinic profile:** set the clinic name, address and phone; check the details before issuing prescriptions and receipts. Saved details appear in the workspace and waiting-room display. Previously finalized prescriptions and issued bills retain original snapshots.
- **Clinic Settings:** set OPD opening/closing hours, daily token limit and whether online booking is allowed. Online queue booking depends on these settings; appointment slots use 15-minute intervals.
- **Doctors:** add linked doctor accounts, edit doctor details and configure availability. Use unique strong passwords.
- **Staff & access:** add receptionists, disable/reactivate receptionist accounts, reset passwords and change your owner password. Enter your current owner password when asked. A reset/deactivation invalidates old sessions. Never share the owner account. Recent account activity covers actions from this module.
- **Reports & Analytics:** choose today, week, month or custom dates; review queue activity, consults, billed/outstanding amounts and collected payments. Export CSV only when needed and save privately.
- **Billing & Receipts:** review recorded bills; void an incorrect unpaid bill when authorized, then issue a corrected bill for the same completed visit. Do not delete or overwrite history.

## Receptionist

1. Open **Patients**. Search by mobile and name before adding a new patient; avoid duplicate records.
2. Open **Appointments** to choose a doctor, date and available time. Check in the scheduled patient to the queue. Reschedule or cancel if necessary.
3. For a walk-in, use **Queue Management**: select patient and doctor, generate token and verify its number. Online booking is subject to configured hours and limits.
4. Follow the doctor's queue and call the next token where your role permits. Use the displayed status and confirm patient identity in person.
5. After the visit is completed, use **Billing & Receipts** to select the visit, enter amounts, create the bill, record the actual payment method and amount, and download or print the receipt. Do not mark paid unless payment has been received. This is not a payment gateway.
6. Use **Waiting Room** and fullscreen mode to display token numbers and doctor names. Do not display the authenticated staff navigation, patient names or private records to patients.

## Doctor

1. Use your own doctor login. Open **Consultations** and select the called token. Start the consultation.
2. Confirm you have the correct patient. Record symptoms, diagnosis, clinical notes and advice as appropriate. Save notes; verify they persist.
3. Review patient medical history. For a prescription, enter the actual clinician-selected medicines and directions, preview and finalize; verify the printed/PDF details. Do not use synthetic demo text or test medicine records for a real patient.
4. Finalize or discard any unfinished prescription draft before completing the consultation.
5. Complete the consultation only once the clinical record is saved. This moves the token to completed and makes the visit available for billing.

## Trouble and support

- If a page cannot load, check connectivity and retry. If signed out, sign in again. Do not repeatedly submit clinical or bill operations when the result is uncertain; reload to confirm the state first.
- If startup reports the wrong database or failed health check, stop and ask the installer/administrator. Do not create or modify databases at random.
- If online booking shows no slots, check OPD hours and pick a different date. Respect clinic scheduling and do not bypass the slot checks.
- If a draft prescription blocks completion, return to it and finalize or discard as appropriate.
- Protect patient and staff information: no public screenshots, chat uploads, shared account passwords, printed records left unattended, or public demo using real data.
- Report issues with role, page and safe error message; omit credentials, patient names, records or exported data.

## Demonstration mode

Use the separate synthetic database made with the installer in demo mode. The sign-in mobile numbers (choose your own passwords during setup) are:

| Role | Demo mobile |
| --- | --- |
| Owner | 0000000901 |
| Doctor | 0000000902 |
| Receptionist | 0000000903 |

Use the clinic ID printed during setup. These mobile numbers are synthetic and must not be used to contact anyone. Demo data contains four named **Demo Patient** records, today's queue, tomorrow's appointment, yesterday's completed consultation and a sample unpaid bill. Actual prescription content is intentionally not prefilled. No real patients or credentials are included. Reinitialize only a new database if a fresh demonstration is needed; never clear an operational database to reset a demo.
