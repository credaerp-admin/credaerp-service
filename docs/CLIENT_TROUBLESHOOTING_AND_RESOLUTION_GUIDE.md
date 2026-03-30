# ArogyaPOS Client Troubleshooting and Resolution Guide

Practical issue-resolution handbook for pharmacy operators and deployment/support engineers.

## 1. Use This Guide When

Use this document if the client says:

- the app is not opening
- login is not working
- printer is not printing
- PDF export is slow or missing
- backup is overdue
- the system feels slow
- reports look wrong
- the license screen is blocking work
- an update did not apply properly

## 2. Golden Rules Before Any Fix

Before making any risky change on a live system:

1. confirm whether billing is currently active
2. confirm whether there is a recent successful backup
3. prefer in-app checks first
4. never experiment directly with PostgreSQL data files

If the issue is not actively blocking billing, avoid invasive changes during peak counter time.

## 3. Fast Triage Checklist

Collect these details first:

- pharmacy name and machine name
- exact screen name
- exact error message, if any
- whether the issue is constant or intermittent
- whether an update was recently applied
- whether printer, network, or power state changed

Useful in-app places:

- `Support & Diagnostics`
- `Database Settings`
- `Printer Settings`
- `Recover Admin Access`
- `Copy Installed Key` or `Export Installed Key`

## 4. Standard Install Location

| Platform | Folder |
| --- | --- |
| Windows | `%USERPROFILE%\\ArogyaPOS` |
| macOS | `~/ArogyaPOS` |

Important files in that folder:

- `ArogyaPOS.jar`
- `config.properties`
- `ArogyaPOS_backup.jar` after an update
- update scripts
- installed documentation under `docs/`

## 5. Symptom-to-Action Matrix

| Symptom | Client Can Try | Engineer Should Check |
| --- | --- | --- |
| app does not open | relaunch, restart machine | JAR present, Java available, PostgreSQL running, config correct |
| login fails | retry carefully, use admin recovery if allowed | branding, correct account, lockout state |
| printer missing | power, cable, refresh printers | OS driver, correct printer selected, paper size |
| PDF feels slow | wait for `Preparing PDF`, do not click repeatedly | app build, first-export warm-up, folder permissions |
| backup overdue | open Database Settings, run manual backup | backup path, PostgreSQL tools, disk space |
| reports look wrong | re-run with correct dates/filters | data correctness, report-specific mapping, app version |
| update failed | stop app and retry update | rollback jar, update file name, install folder |

## 6. If The App Does Not Open

### Client Can Do

1. close any already-running ArogyaPOS window
2. launch again from desktop shortcut
3. restart the machine once
4. confirm PostgreSQL is installed and running

### Engineer Should Do

1. confirm the install folder still contains `ArogyaPOS.jar`
2. confirm `config.properties` exists and DB values are correct
3. confirm Java 17 is available
4. confirm PostgreSQL service is running
5. if the issue started after update, roll back to `ArogyaPOS_backup.jar`

### Likely Resolution

- missing or broken JAR: reinstall or reapply update
- wrong DB configuration: correct `config.properties`
- PostgreSQL down: start PostgreSQL and relaunch

## 7. If Login Fails

### Client Can Do

1. re-check username, password, and caps lock
2. wait if a temporary lockout is shown
3. use `Recover Admin Access` if site policy allows self-recovery

### Engineer Should Do

1. confirm the intended pharmacy branding or tenant is loading
2. confirm the correct admin account is being used
3. guide the client through in-app admin recovery if needed

### Likely Resolution

- credential typo: retry carefully
- lockout: wait for the window to clear
- forgotten admin password: use in-app recovery

## 8. If License Is Blocking Work

### Client Can Do

1. open the license screen
2. use `Copy Installed Key` or `Export Installed Key`
3. reapply the same key on the same machine if instructed

### Engineer Should Do

1. verify whether the issue is on the same machine or a replacement machine
2. reuse the installed key if it is the same machine
3. issue a new license only when machine-specific policy requires it

### Important

License-generation tooling is vendor-only and is intentionally not part of the client bundle or client JAR.

## 9. If Printer Is Not Printing

### Client Can Do

1. check that the printer is powered on and connected
2. open `Settings > Printer Settings`
3. refresh printer list
4. run test print
5. verify the selected printer and paper size

### Engineer Should Do

1. confirm the printer exists in the operating system
2. confirm the OS driver is installed
3. confirm the selected ArogyaPOS printer matches the real device
4. verify thermal or A4 size selection

### Likely Resolution

- no OS printer: install or repair driver
- wrong printer selected: save the correct printer
- paper mismatch: fix the paper size setting

## 10. If PDF Export Is Slow Or Not Coming

### Client Can Do

1. wait for the `Preparing PDF` popup
2. do not click export repeatedly
3. verify the destination folder is writable
4. check disk space if exports are not saving

### Engineer Should Do

1. confirm the app is on the latest build
2. confirm whether the delay happens only on first export after startup
3. confirm the machine has write access to the save folder

### Likely Resolution

- first-export warm-up: acceptable if later exports are faster
- permission problem: export to a writable folder

## 11. If Backup Warning Appears

### Client Can Do

1. open `Settings > Database Settings`
2. check `Last Backup`
3. check `Next Backup`
4. run a manual backup once

### Engineer Should Do

1. confirm auto backup is enabled
2. confirm backup path is writable
3. confirm `pg_dump`, `pg_restore`, and `psql` are available
4. confirm system clock and disk space are healthy
5. confirm off-site sync is active if configured

### Likely Resolution

- missed schedule: startup catch-up or manual backup resolves it
- missing PostgreSQL tools: install them
- permission issue: fix backup folder access

## 12. If The System Feels Slow

### Client Can Do

1. close unnecessary programs
2. restart the machine if it has been running for a long time
3. note the exact screen where slowness occurs

### Engineer Should Do

1. confirm latest production performance indexes are applied
2. confirm PostgreSQL is local and healthy
3. confirm the machine is not low on RAM or disk
4. isolate the exact screen or flow using support diagnostics

### Likely Resolution

- missing indexes: apply the current performance index script
- machine health issue: free disk, restart, or reduce OS load
- screen-specific issue: escalate with exact workflow details

## 13. If Reports Look Wrong

### Client Can Do

1. confirm the date range and filters
2. confirm the issue is not only on one exported copy
3. re-open the report and check again

### Engineer Should Do

1. identify the exact report name
2. confirm whether the issue is display-only or data-level
3. compare report output with a known invoice, return, or purchase record

### Likely Resolution

- wrong filter: rerun with correct period
- data-maintenance issue: correct source master or transaction data
- build issue: update to current release

## 14. If Update Did Not Apply

### Client Can Do

1. close the app completely
2. confirm the new file is named `ArogyaPOS_update.jar`
3. rerun the update shortcut

### Engineer Should Do

1. confirm the update file was copied to the installed app folder
2. confirm the old app is not still locking the JAR
3. if needed, roll back to `ArogyaPOS_backup.jar` and retry later

## 15. What Should Never Be Done On A Live Machine

- do not delete the install folder casually
- do not move or edit PostgreSQL data files manually
- do not run updates in active billing hours without planning
- do not overwrite config without understanding the impact
- do not keep retrying export or print buttons rapidly if the system is already processing

## 16. Related Documents

- [Pharmacy Client User Guide](PHARMACY_CLIENT_USER_GUIDE.md)
- [Deployment Engineer Guide](DEPLOYMENT_ENGINEER_GUIDE.md)
- [Backup and Recovery Guide](../deploy/README_BACKUP_GUIDE.md)
- [Install and Update Guide](../deploy/README_UPDATER.md)
