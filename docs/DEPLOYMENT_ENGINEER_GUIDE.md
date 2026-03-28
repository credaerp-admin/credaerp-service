# ArogyaPOS Deployment Engineer Guide

Guide for the engineer or vendor operator who prepares the release bundle, installs the app on a new client machine, updates an existing client, and performs the go-live checks.

## 1. Deployment Model

ArogyaPOS is designed for:

- single-counter local deployment
- local PostgreSQL database
- desktop launcher based startup
- zero-loss application update by replacing the application JAR

The application code and the PostgreSQL data are separate. Your job during deployment is to:

- place the application files correctly
- verify the machine prerequisites
- preserve the database and config during update
- confirm the core billing and print flows after install

## 2. What Ships In The Release Bundle

The release bundle now includes:

- `ArogyaPOS.jar`
- `install_client.bat` and `install_client.command`
- `update_arogya.bat` and `update_arogya.sh`
- `start.bat` and `start.sh`
- `reset-admin.*` and `recover-license.*`
- client and deployment documentation
- `config.template.properties`

## 3. Easiest Release Packaging Flow

For engineering use, the compact path is:

Windows:

1. Build or place the final JAR as `ArogyaPOS.jar` in repo root, or generate `target/pos-1.0-SNAPSHOT.jar`.
2. Run `deploy\\build_release_bundle.bat`.
3. Send the generated zip from `dist\\`.

macOS:

1. Build or place the final JAR as `ArogyaPOS.jar` in repo root, or generate `target/pos-1.0-SNAPSHOT.jar`.
2. Run `./deploy/build_release_bundle.sh`.
3. Send the generated zip from `dist/`.

This is the recommended replacement for manually collecting files.

## 4. Machine Prerequisites

Before install on the client machine, confirm:

- Java 17 runtime is installed
- PostgreSQL is installed and reachable
- database credentials are correct
- `pg_dump`, `pg_restore`, and `psql` are available on PATH
- printer driver is installed if the site uses a physical printer
- the client has local write access to their home directory

## 5. New Client Installation

### Windows

1. Extract the release zip.
2. Double-click `install_client.bat`.
3. The installer copies the app into `%USERPROFILE%\\ArogyaPOS`.
4. The installer creates desktop shortcuts:
   - `ArogyaPOS`
   - `Update ArogyaPOS`
5. Launch ArogyaPOS from the desktop icon.

### macOS

1. Extract the release zip.
2. Double-click `install_client.command`.
3. The installer copies the app into `~/ArogyaPOS`.
4. The installer creates desktop launchers:
   - `ArogyaPOS.command`
   - `Update ArogyaPOS.command`
5. Launch ArogyaPOS from the desktop launcher.

### Important installer behavior

- Existing `config.properties` is preserved.
- Existing PostgreSQL data is not touched.
- If external config is missing, the installer creates it from `config.template.properties`.

## 6. Existing Client Update

### Standard flow

1. Confirm recent successful backup.
2. Ask the client to close ArogyaPOS.
3. Copy the new JAR into the installed app folder as:
   - `ArogyaPOS_update.jar`
4. Run:
   - `Update ArogyaPOS` desktop shortcut on Windows
   - `Update ArogyaPOS.command` on macOS

### Installed app folder

Windows:

- `%USERPROFILE%\\ArogyaPOS`

macOS:

- `~/ArogyaPOS`

### What the updater does

- closes the app
- backs up the current JAR as `ArogyaPOS_backup.jar`
- replaces the app JAR
- restarts the app

It does not:

- delete the PostgreSQL database
- delete user data
- reset configuration

## 7. Production Database Step

Before go-live or before upgrading an older client database, run:

- [performance_indexes.sql](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/performance_indexes.sql)

This is especially important for:

- inventory search
- sales and procurement registers
- return history
- inventory intelligence cold-cache performance

## 8. Post-Install / Post-Update Smoke Checklist

Minimum sign-off:

1. login works
2. dashboard opens
3. POS terminal opens
4. item search works
5. purchase screen opens
6. reports screen opens
7. one invoice save works
8. one report export works
9. printer test or PDF fallback works
10. Database Settings shows backup status

## 9. First Go-Live Configuration Checklist

Confirm these before handing over:

- company profile details
- GSTIN and license details
- invoice prefixes
- printer selection and paper size
- backup path and auto backup schedule
- admin account and role users
- tax masters
- at least one test customer and one test vendor if training/demo is needed

## 10. Recovery Tools

In-app first:

- `Recover Admin Access` on login screen
- `Copy Installed Key` / `Export Installed Key` on license screen

Fallback scripts in install folder:

- `reset-admin.bat` / `reset-admin.sh`
- `recover-license.bat` / `recover-license.sh`

## 11. What Not To Do

Do not:

- manually replace PostgreSQL data files
- delete `%USERPROFILE%\\ArogyaPOS` or `~/ArogyaPOS` during routine update
- run updates during active billing
- overwrite `config.properties` on a live client without reason
- skip backup verification before major update

## 12. Recommended Support Handover

Before leaving the site, ensure the client knows:

- which desktop icon starts the app
- which icon applies updates
- where backup status is shown
- how to export the installed license
- how to recover admin access from the login screen

## 13. Summary

The intended compact deployment flow is:

1. build release bundle
2. send zip
3. run one-click installer
4. run smoke check
5. use one-click updater for future patches
