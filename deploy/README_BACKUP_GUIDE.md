# ArogyaPOS Backup and Recovery Guide

Backup discipline guide for local pharmacy deployments.

## 1. Why This Matters

ArogyaPOS runs locally at the pharmacy, so the live database is on the client machine. Backup health is therefore a production requirement, not a nice-to-have.

## 2. What The Application Already Supports

ArogyaPOS supports:

- daily automatic backup
- manual backup from Database Settings
- startup catch-up backup if the machine missed the scheduled time
- overdue-backup warnings in multiple screens

Inside the app, open `Settings > Database Settings` and verify:

- `Auto Backup` is enabled
- `Schedule` is daily
- `Last Backup` shows a recent successful backup
- `Next Backup` shows the upcoming planned backup

## 3. What Must Be Done On Every Client Machine

### Step 1: Enable Automatic Backup

1. open Database Settings
2. turn Auto Backup on
3. choose a daily time when the system is usually on

### Step 2: Run One Manual Backup

1. verify the backup path is valid
2. run a manual backup
3. confirm the file is created successfully

### Step 3: Verify Ongoing Health

Check:

- Dashboard backup warning state
- Support & Diagnostics backup state
- Database Settings `Last Backup`
- Database Settings `Next Backup`

## 4. Standard Install Location

| Platform | Install Folder |
| --- | --- |
| Windows | `%USERPROFILE%\\ArogyaPOS` |
| macOS | `~/ArogyaPOS` |

## 5. Off-Site Protection Is Strongly Recommended

Local backup alone is not enough against:

- hard disk failure
- theft
- ransomware
- fire
- accidental deletion

Recommended setup:

1. install Google Drive for Desktop or another sync tool
2. use a dedicated pharmacy account
3. sync the ArogyaPOS backup folder to the cloud

Typical result:

- ArogyaPOS writes the backup locally
- the sync tool uploads it automatically
- recovery remains possible even if the original machine is lost

## 6. How To Confirm Backup Is Healthy

Check all of the following:

- Database Settings shows a recent `Last Backup`
- Database Settings shows a valid `Next Backup`
- Dashboard is not warning that backup is overdue
- Support & Diagnostics reports healthy backup state
- backup folder contains recent files
- cloud sync is logged in and syncing if configured

## 7. If The Scheduled Backup Was Missed

If the machine was off at the scheduled time:

- the app attempts a startup catch-up backup on next launch

If backup is still overdue:

1. open Database Settings
2. run a manual backup
3. check folder permissions
4. check disk space
5. verify PostgreSQL tools are available

## 8. Before A Major Update

Before any important patch:

1. confirm a recent successful backup exists
2. run one more manual backup
3. keep the backup file both locally and off-site if possible

The updater protects the app JAR. Backup policy protects business data.

## 9. During Machine Failure Or Replacement

If the original machine is damaged or lost:

1. install ArogyaPOS on the replacement machine
2. install PostgreSQL if required
3. download the latest backup from local or cloud storage
4. restore the database
5. handle licensing according to same-machine or new-machine policy

Important:

- same-machine license recovery can use installed-key export
- new-machine licensing may require a reissued license

## 10. In-App Tools To Use First

- Dashboard backup warning
- Database Settings
- Support & Diagnostics
- Copy Installed Key or Export Installed Key
- Recover Admin Access

Vendor-only CLI recovery tools are intentionally not part of the client release bundle.

## 11. Minimum Production Standard

Every live site should have:

- automatic backup enabled
- one verified manual backup
- off-site sync if possible
- routine check of `Last Backup` and `Next Backup`
- at least one responsible person who knows where backup health is shown

## 12. One-Line Rule

If there is no recent successful backup, the system is not truly production-safe.
