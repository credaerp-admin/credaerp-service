# ArogyaPOS

Local pharmacy desktop software with billing, inventory, procurement, compliance, backup, and recovery in one install.

## Current Deployment Model

- Runtime: Java 25
- Database: local PostgreSQL on the client machine
- App home:
  - Windows: `%USERPROFILE%\ArogyaPOS`
  - macOS: `~/ArogyaPOS`
- Seed data:
  - medicines: `src/main/resources/data/medicines.csv`
  - HSN: `src/main/resources/data/hsn.json`
- Client entrypoint:
  - Windows: `ArogyaPOS.bat`
  - macOS: `ArogyaPOS.command`

The same client launcher now handles first-time install, app update, medicine catalog update staging, and normal launch.

## Docs

- [Engineer Guide](docs/DEPLOYMENT_ENGINEER_GUIDE.md)
- [Client Guide](docs/PHARMACY_CLIENT_USER_GUIDE.md)

## Build A Release

```bash
env JAVA_HOME=$(/usr/libexec/java_home -v 25) mvn clean package -DskipTests
./deploy/build_release_bundle.sh
./deploy/build_release_bundle.sh --with-runtime
```

Windows:

```bat
mvn clean package -DskipTests
deploy\build_release_bundle.bat
deploy\build_release_bundle.bat --with-runtime
```

## What The Client Gets

A release bundle now contains only the files needed for the client:

- `ArogyaPOS.jar`
- `ArogyaPOS.bat`
- `ArogyaPOS.command`
- `config.template.properties`
- `docs/PHARMACY_CLIENT_USER_GUIDE.md`
- `runtime/` when building with `--with-runtime`
- optional `medicines_update.csv` when you place one in `deploy/` before building

## Client Flow

1. Extract the release zip.
2. Double-click `ArogyaPOS.bat` or `ArogyaPOS.command`.
3. The launcher copies the app into the client install folder if needed.
4. If the bundle contains a newer JAR, it updates the installed app automatically.
5. If the bundle contains `medicines_update.csv`, it stages that file automatically.
6. It then starts ArogyaPOS.

No separate install, update, or sync launcher is required anymore.

## Medicine Catalog Updates

The bundled seed file currently contains 253,974 lines in `src/main/resources/data/medicines.csv`.

When the medicine list changes:

1. Prepare an update CSV as `medicines_update.csv`.
2. Use either of these paths:
   - place it beside `ArogyaPOS.bat` / `ArogyaPOS.command` before shipping the bundle
   - or copy it directly into the client updates folder:
     - Windows: `%USERPROFILE%\ArogyaPOS\updates`
     - macOS: `~/ArogyaPOS/updates`
3. Open the same `ArogyaPOS` launcher.
4. On startup the app imports the update and archives it as `medicines_update_applied_*.csv`.

### Automatic Remote Updates (optional)

If you host a trusted CSV URL, ArogyaPOS can auto-sync updates:

1. Open external config:
   - Windows: `%USERPROFILE%\ArogyaPOS\config.properties`
   - macOS: `~/ArogyaPOS/config.properties`
2. Set:
   - `app.medicine.update.auto.enabled=true`
   - `app.medicine.update.url=<direct CSV URL>`
   - optional interval/timeouts:
     - `app.medicine.update.check.interval.hours=24`
     - `app.medicine.update.connect.timeout.ms=8000`
     - `app.medicine.update.read.timeout.ms=20000`
3. Launch ArogyaPOS normally.

The app checks the remote source on interval, stages `medicines_update.csv` in `~/ArogyaPOS/updates`, imports it on startup, and archives applied files.

Recommended public source (India market dataset):

- `https://raw.githubusercontent.com/junioralive/Indian-Medicine-Dataset/main/DATA/updated_indian_medicine_data.csv`

HSN data is not sourced from CSV anymore. The active offline source is `src/main/resources/data/hsn.json`.

## Support Tools

Developer-only recovery scripts remain in the workspace:

- `recover-license.sh` / `recover-license.bat`
- `reset-admin.sh` / `reset-admin.bat`
- `scripts/setup_license_keys.sh` / `scripts/setup_license_keys.bat`
