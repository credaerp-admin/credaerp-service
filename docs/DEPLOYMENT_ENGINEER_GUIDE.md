# ArogyaPOS Deployment Guide

## 1. Current Architecture

- Runtime: Java 25
- Database: PostgreSQL on the client machine
- App home:
  - Windows: `%USERPROFILE%\ArogyaPOS`
  - macOS: `~/ArogyaPOS`
- App seed sources:
  - medicines: `src/main/resources/data/medicines.csv`
  - HSN: `src/main/resources/data/hsn.json`
- Client launcher:
  - Windows: `ArogyaPOS.bat`
  - macOS: `ArogyaPOS.command`

The launcher is now the only client entrypoint. It installs, updates, stages medicine updates, and launches the app.

## 2. Standard Release Commands

macOS:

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

Use `--with-runtime` for the normal client handoff when you want the bundle to carry Java and PostgreSQL with it. Use the lean bundle only when the client machine already has the required runtime and database setup.

## 3. Bundle Contents

Each release bundle now ships only:

- `ArogyaPOS.jar`
- `ArogyaPOS.bat`
- `ArogyaPOS.command`
- `config.template.properties`
- `docs/PHARMACY_CLIENT_USER_GUIDE.md`
- `runtime/` when bundled
- `medicines_update.csv` only if you intentionally place `deploy/medicines_update.csv` before building

The old split of `install_client`, `update_arogya`, `start`, and `sync_database` has been removed from the client path.

## 4. Client Handoff

1. Build the release zip.
2. Send the zip to the client.
3. Client extracts it.
4. Client double-clicks:
   - `ArogyaPOS.bat` on Windows
   - `ArogyaPOS.command` on macOS

What the launcher does:

- creates the install folder if missing
- copies or refreshes `ArogyaPOS.jar`
- copies docs, config template, assets, and bundled runtime if present
- creates one desktop launcher
- stages `medicines_update.csv` if shipped beside it
- starts bundled PostgreSQL if the full bundle contains it
- creates `pos_db` if PostgreSQL tools are available
- launches the app

## 5. Medicine Master Update Flow

The seed catalog currently lives at `src/main/resources/data/medicines.csv` and contains 253,974 lines.

For government or vendor master updates, keep the client flow simple:

### Option A: Ship It Inside A Release Bundle

1. Prepare the incremental or replacement update CSV as `deploy/medicines_update.csv`.
2. Build the bundle.
3. Send the zip.
4. Client opens the same `ArogyaPOS` launcher once.

The launcher stages the CSV into the install updates folder automatically.

### Option B: Send Only The CSV

Client copies `medicines_update.csv` into:

- Windows: `%USERPROFILE%\ArogyaPOS\updates`
- macOS: `~/ArogyaPOS/updates`

Then the client opens the same `ArogyaPOS` launcher.

On startup, `DatabaseInitializer` imports the file and archives it as:

- `medicines_update_applied_YYYYMMDD_HHMMSS.csv`

## 6. HSN Data

HSN is no longer driven by a CSV file in the deployment path.

- Active source: `src/main/resources/data/hsn.json`
- The legacy `tools/HSNCodes.csv` is not part of the runtime flow

## 7. Files To Keep In The Repo

Required for the current deployment flow:

- `README.md`
- `docs/DEPLOYMENT_ENGINEER_GUIDE.md`
- `docs/PHARMACY_CLIENT_USER_GUIDE.md`
- `deploy/build_release_bundle.sh`
- `deploy/build_release_bundle.bat`
- `deploy/ArogyaPOS.command`
- `deploy/ArogyaPOS.bat`
- `deploy/config.template.properties`

## 8. Support Operations

These remain developer-only tools and are not part of the client launch path:

- `recover-license.sh` / `recover-license.bat`
- `reset-admin.sh` / `reset-admin.bat`
- `scripts/setup_license_keys.sh` / `scripts/setup_license_keys.bat`

## 9. Troubleshooting

### Java not found

Use the full bundle, or install Java 25 first.

### PostgreSQL not reachable

- If using a full bundle, confirm bundled PostgreSQL exists in `runtime/pgsql`.
- If using a lean bundle, confirm local PostgreSQL is installed and listening on `localhost:5432`.

### New medicine update did not apply

- confirm the file is named `medicines_update.csv`
- confirm it is inside the client updates folder or next to the launcher before opening the bundle
- confirm the app archived it after startup
