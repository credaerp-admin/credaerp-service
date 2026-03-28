=============================================================
 AROGYAPOS BACKUP AND DISASTER RECOVERY GUIDE
=============================================================

PURPOSE
-------
ArogyaPOS is a local pharmacy application. The live database is on the pharmacy machine,
so backup discipline is critical.

This guide explains:
- how automatic backup works
- what the client should verify
- how to add off-site protection
- what to do during machine failure


1. WHAT THE APPLICATION ALREADY DOES
------------------------------------

ArogyaPOS supports:

- daily automatic backup
- manual backup from Database Settings
- startup catch-up backup if the machine was off at the scheduled time
- backup health warnings if the last successful backup is too old

Inside the application, open:

  Settings > Database Settings

Check these fields:

- Auto Backup: Enabled
- Schedule: Daily
- Last Backup: should show a recent successful backup
- Next Backup: should show the next planned backup


2. WHAT MUST BE DONE ON EVERY CLIENT MACHINE
--------------------------------------------

The standard install location created by the installer is:

- Windows: `%USERPROFILE%\ArogyaPOS`
- macOS: `~/ArogyaPOS`

Step 1: Enable automatic backup
- Open Database Settings
- Turn Auto Backup on
- Choose a daily time when the system is usually on

Step 2: Run one manual backup
- Confirm the backup path is valid
- Confirm the backup file is created successfully

Step 3: Verify backup health
- Check dashboard or support diagnostics for backup warning state
- If last successful backup is older than 24 hours, resolve immediately


3. OFF-SITE PROTECTION (STRONGLY RECOMMENDED)
---------------------------------------------

Local backup alone is not enough against:

- hard disk failure
- ransomware
- theft
- fire
- accidental deletion

Recommended setup:

1. Install Google Drive for Desktop or another sync tool.
2. Create or use a dedicated pharmacy account.
3. Sync the ArogyaPOS backup folder to the cloud.

Typical result:
- ArogyaPOS creates the backup locally
- the cloud sync tool uploads it automatically
- recovery is possible even if the machine is completely lost


4. HOW TO CONFIRM THE BACKUP SYSTEM IS HEALTHY
----------------------------------------------

Check all of the following:

- Database Settings shows a recent Last Backup
- Database Settings shows a valid Next Backup
- Dashboard is not warning that backup is overdue
- Support & Diagnostics shows healthy backup state
- Backup folder contains recent backup files
- Off-site sync tool is logged in and actively syncing


5. WHAT TO DO IF THE CLIENT MISSED THE SCHEDULED BACKUP
-------------------------------------------------------

If the pharmacy machine was off at the scheduled time:

- ArogyaPOS will attempt a startup catch-up backup on the next launch

If backup is still overdue:

1. Open Database Settings
2. Run a manual backup
3. Check folder permissions and available disk space
4. Check that PostgreSQL tools are available on the machine


6. WHAT TO DO BEFORE A MAJOR UPDATE
-----------------------------------

Before applying any important patch:

1. Confirm a recent successful backup exists
2. Run one manual backup
3. Keep the backup file in both local and off-site storage

This is separate from the updater. The updater protects the application JAR, not the backup policy.


7. WHAT TO DO DURING MACHINE FAILURE
------------------------------------

If the original machine is damaged or lost:

1. Install ArogyaPOS on the replacement machine
2. Install PostgreSQL if required
3. Download the latest backup from local backup storage or cloud sync
4. Restore the database using the restore flow
5. Reapply the same installed license only if the machine/license policy allows it

Important:
- Same-machine license recovery can use the installed key export
- New-machine licensing may require reissue depending on hardware binding


8. SUPPORT AND ESCALATION
-------------------------

Use these in-app tools first:

- Support & Diagnostics
- Backup status on Dashboard
- Database Settings
- Copy Installed Key / Export Installed Key on license screen
- Recover Admin Access on login screen

Fallback scripts are also available:

- reset-admin.sh / reset-admin.bat
- recover-license.sh / recover-license.bat


9. MINIMUM STANDARD FOR EVERY PRODUCTION CLIENT
-----------------------------------------------

Every live pharmacy should have:

- automatic backup enabled
- verified manual backup
- off-site backup sync
- backup health checked routinely
- at least one person who knows how to verify Last Backup and Next Backup


10. ONE-LINE RULE
-----------------

If there is no recent successful backup, the system is not truly production-safe.
