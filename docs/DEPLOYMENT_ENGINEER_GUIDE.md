# ArogyaPOS Deployment Engineer Guide

Field guide for the engineer or vendor operator who packages the release, installs it on a new client machine, updates an existing client, and signs off go-live readiness.

## 1. Deployment At A Glance

| Topic | Standard |
| --- | --- |
| Deployment style | single-counter local desktop deployment |
| Database | local PostgreSQL |
| Client runtime | desktop launcher plus local JAR |
| Update model | one-click updater that replaces application JAR only |
| Data safety principle | application code and PostgreSQL data remain separate |

## 2. What The Engineer Is Responsible For

- prepare a clean release bundle
- install the app into the standard client folder
- preserve live config and live database during updates
- verify printer, backup, and core operational flows
- hand over the machine with clear operator guidance

## 3. Release Bundle Contents

The standard release bundle should contain:

- `ArogyaPOS.jar`
- `install_client.bat` and `install_client.command`
- `update_arogya.bat` and `update_arogya.sh`
- `start.bat` and `start.sh`
- `config.template.properties`
- core documentation in Markdown

The packaged client JAR must also contain the offline seed datasets:

- `data/medicine_master_seed.csv`
- `data/hsn.json`

Vendor-only recovery or license-generation tooling must not be included in the client bundle.

## 4. Recommended Packaging Flow

### Windows

1. build or place the final JAR as `ArogyaPOS.jar`, or generate `target/pos-1.0-SNAPSHOT.jar`
2. run `deploy\\build_release_bundle.bat`
3. send the generated zip from `dist\\`

### macOS

1. build or place the final JAR as `ArogyaPOS.jar`, or generate `target/pos-1.0-SNAPSHOT.jar`
2. run `./deploy/build_release_bundle.sh`
3. send the generated zip from `dist/`

This is the preferred flow. Do not manually assemble release folders from workspace files.

## 5. Machine Prerequisites

Before install, confirm:

- Java 17 runtime is present
- PostgreSQL is installed and reachable
- `pg_dump`, `pg_restore`, and `psql` are available
- correct database credentials are ready (and will be stored on the client machine in `config.properties`)
- the user has write access to their home directory
- printer driver is installed if the site uses physical printing

## 6. Standard Install Paths

| Platform | Installed Folder |
| --- | --- |
| Windows | `%USERPROFILE%\\ArogyaPOS` |
| macOS | `~/ArogyaPOS` |

The installer also creates desktop launchers for app start and update.

## 6.1 External Config (Mandatory For Prod)

The app reads database settings from an external config file first:

- Windows: `%USERPROFILE%\\ArogyaPOS\\config.properties`
- macOS: `~/ArogyaPOS/config.properties`

Before first launch, ensure:

- `db.url` is correct for the local PostgreSQL instance
- `db.user` is correct
- `db.password` is set (templates ship with a blank password so production credentials are not embedded in the release bundle)

## 7. New Client Installation

### Windows

1. extract the release zip
2. run `install_client.bat`
3. verify desktop shortcuts are created
4. launch the app from the desktop icon

### macOS

1. extract the release zip
2. run `install_client.command`
3. verify desktop launchers are created
4. launch the app from the desktop launcher

### Installer Behavior To Expect

- preserves existing `config.properties`
- creates `config.properties` from template if missing
- copies documentation into the installed `docs` folder
- does not touch existing PostgreSQL data
- on the first application launch for a brand-new site, imports the bundled medicine master and HSN master into the local database

## 8. Existing Client Update

### Standard Update Flow

1. confirm a recent successful backup
2. ask the client to close ArogyaPOS
3. place the new file in the install folder as `ArogyaPOS_update.jar`
4. run:
   - `Update ArogyaPOS` on Windows
   - `Update ArogyaPOS.command` on macOS

### What The Updater Does

- closes the running app
- keeps a rollback copy as `ArogyaPOS_backup.jar`
- replaces the main app JAR
- restarts the application

It does not:

- delete the database
- delete billing data
- reset user configuration

## 9. Mandatory Database Step For Older Sites

Before go-live or while upgrading an older production database, run:

- [performance_indexes.sql](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/performance_indexes.sql)

This is particularly important for:

- inventory search
- sales and procurement registers
- return history
- inventory intelligence cold-cache behavior

## 10. Post-Install Smoke Checklist

Minimum sign-off:

1. login works
2. dashboard opens
3. POS opens
4. item search works
5. purchase screen opens
6. reports screen opens
7. one invoice save works
8. one report export or print works
9. printer test or PDF fallback works
10. Database Settings shows healthy backup information

## 11. First Go-Live Configuration Checklist

Before handover, confirm:

- company profile
- GSTIN and drug license details
- invoice prefix settings
- printer selection and paper size
- backup path and daily auto-backup schedule
- admin account and live user accounts
- tax masters
- at least one usable vendor and customer if training or demo is needed

## 12. Recovery Model

### Client-Facing Recovery

- `Recover Admin Access` on login screen
- `Copy Installed Key` and `Export Installed Key` on license screen

### Vendor-Only Recovery

CLI recovery or license-generation tooling stays in the engineering workspace only. It should not be copied to client systems.

## 13. What Not To Do

- do not manually replace PostgreSQL data files
- do not delete the install folder during routine update
- do not overwrite live `config.properties` casually
- do not update during active billing unless scheduled
- do not ship support-only scripts or classes to the client

## 14. Handover To The Client

Before leaving the site, ensure the client knows:

- which icon starts the app
- which icon applies updates
- where to check backup status
- how to use PDF fallback if the printer is unavailable
- how to recover admin access or export the installed license on the same machine

## 15. Related Documents

- [Documentation Hub](README.md)
- [Pharmacy Client User Guide](PHARMACY_CLIENT_USER_GUIDE.md)
- [Client Troubleshooting and Resolution Guide](CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md)
- [Backup and Recovery Guide](../deploy/README_BACKUP_GUIDE.md)
- [Install and Update Guide](../deploy/README_UPDATER.md)
