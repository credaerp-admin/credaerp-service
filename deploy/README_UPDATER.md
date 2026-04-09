# ArogyaPOS Install and Update Guide

Compact guide for safe installation and zero-loss software updates.

## 1. Purpose

This flow exists so the application can be installed or patched without touching the client's live PostgreSQL data.

## 2. What This Flow Is For

Use the installer when:

- a new client machine is being prepared
- the app needs to be placed in the standard client folder
- desktop launchers should be created automatically

Use the updater when:

- a bug fix is ready
- a feature release is ready
- the client needs a patched application JAR

## 3. What The Flow Does Not Do

The install and update flow does not:

- delete the database
- reset user data
- clear transaction history

## 4. Standard File Locations

| Platform | Install Folder |
| --- | --- |
| Windows | `%USERPROFILE%\\ArogyaPOS` |
| macOS | `~/ArogyaPOS` |

External config file (this is what the app reads first):

| Platform | Config Path |
| --- | --- |
| Windows | `%USERPROFILE%\\ArogyaPOS\\config.properties` |
| macOS | `~/ArogyaPOS/config.properties` |

Important rules:

- do not embed real database passwords inside the shipped release bundle
- set `db.password` on the client machine in `config.properties`
- installers and launchers will create `config.properties` from template if missing, but will not overwrite an existing one

Desktop launchers created by the installer:

- `ArogyaPOS`
- `Update ArogyaPOS`

## 5. New Client Installation

### Windows

1. extract the release zip
2. double-click `install_client.bat`
3. start the app from the desktop shortcut

### macOS

1. extract the release zip
2. double-click `install_client.command`
3. start the app from the desktop launcher

### What The Installer Does

- copies application files into the standard ArogyaPOS folder
- preserves existing `config.properties` if already present
- creates `config.properties` from template if missing
- creates desktop launchers
- does not touch the PostgreSQL database
- on a brand-new install, the first application launch seeds the bundled medicine master and HSN master into the local database

## 6. Before Sending An Update

Always do these checks first:

1. confirm the client has a recent successful backup
2. confirm the update JAR is the correct build
3. confirm the client knows the installed ArogyaPOS folder location
4. ensure only one update JAR will be placed in the folder

Recommended instruction to the client:

- close ArogyaPOS fully
- verify backup health if possible
- keep only one update file in the install folder

## 7. Standard Client Update Flow

1. send the new JAR to the client
2. client places it in the installed app folder as `ArogyaPOS_update.jar`
3. client runs:
   - `Update ArogyaPOS` on Windows
   - `Update ArogyaPOS.command` on macOS

## 8. What The Updater Does Safely

The updater is expected to:

- stop the running ArogyaPOS application
- keep a rollback copy of the current JAR
- replace the old application JAR with the new one
- restart the app through the normal launcher

Database safety rule:

- PostgreSQL data is not replaced by the updater
- only the application code changes
- existing medicine or HSN master data is not re-imported if those tables already contain data

## 9. Rollback Plan

If the new build causes issues:

1. stop the app
2. restore the backup JAR created by the updater
3. restart the older version
4. keep the latest database backup safe before retrying another patch

## 10. Best Practice For Production Patches

For every production patch:

- confirm a fresh backup exists
- patch outside the busiest billing window
- run a quick smoke check after restart
- verify printer, POS, inventory, purchase, and reports open correctly

## 11. What The Client Should Be Told Clearly

- the update changes software, not live business data
- the file name must remain `ArogyaPOS_update.jar`
- the database should never be moved manually during routine updates
- updates should not be run during active billing unless planned

## 12. Summary

Two operating rules:

1. install once with the one-click installer
2. patch later with the one-click updater

Do not manually replace or move live PostgreSQL data during normal install or update work.
