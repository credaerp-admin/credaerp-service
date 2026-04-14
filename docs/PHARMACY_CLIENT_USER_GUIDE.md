# ArogyaPOS Client Guide

## 1. Open The App

Use the single launcher:

- Windows: `ArogyaPOS.bat`
- macOS: `ArogyaPOS.command`

That same file is used for:

- first-time install
- normal daily launch
- application updates
- medicine catalog updates

## 2. First Run

On the first run the launcher prepares the install folder and starts the app.

Install folder:

- Windows: `%USERPROFILE%\ArogyaPOS`
- macOS: `~/ArogyaPOS`

The first launch can take a few minutes because the app prepares the database and loads the offline medicine and HSN master data. Do not close it during that first startup.

## 3. Normal Daily Use

1. Double-click the same `ArogyaPOS` launcher.
2. Log in.
3. Work normally in POS, inventory, procurement, reports, and settings.

## 4. App Update

When you receive a new ArogyaPOS zip:

1. Extract it.
2. Double-click the same `ArogyaPOS` launcher inside that new folder.

It updates the installed app automatically and then starts it. You do not need a separate updater.

## 5. Medicine Catalog Update

If you receive a medicine list update from support:

### Simple path

1. Copy `medicines_update.csv` into:
   - Windows: `%USERPROFILE%\ArogyaPOS\updates`
   - macOS: `~/ArogyaPOS/updates`
2. Open the same `ArogyaPOS` launcher.

### Alternate path

If support sends a small bundle that already contains `medicines_update.csv`, just double-click the same launcher from that extracted folder once.

The app imports the update automatically and archives it after it is applied.

## 6. Config File

If support asks you to check the database config:

- Windows: `%USERPROFILE%\ArogyaPOS\config.properties`
- macOS: `~/ArogyaPOS/config.properties`

Do not edit this unless support tells you to.

## 7. If Something Fails

### Java error

Use the full support bundle or ask support to install Java 25.

### Database error

Ask support to verify PostgreSQL on the machine.

### Medicine update did not reflect

Check that:

- the file name is exactly `medicines_update.csv`
- it was copied into the `updates` folder
- the app was opened after copying the file

### License or admin recovery

These are support-only operations. Contact your deployment engineer.
