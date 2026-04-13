# ArogyaPOS

Local pharmacy operations software for single-counter deployment with billing, inventory, procurement, compliance, backup, and recovery in one system.

## What It Does

| Area | What It Covers |
| --- | --- |
| POS Terminal | barcode/name search, hold/resume, split payment, loyalty, credit note |
| Customer Operations | customer master, dues, payment receipts, loyalty redemption |
| Inventory | item master, stock entry, stock adjustment, expiry issue/register, shortage queue, intelligence |
| Procurement | purchase entry, receive against PO, vendor payment, purchase return, debit note |
| Reports | day book, sales, purchase, returns, profitability, stock and movement reports |
| Compliance | GSTR-1, HSN summary, H1, narcotics, audit logs |
| Settings and Safety | printer setup, company profile, automatic backup, diagnostics, recovery |

## Documentation

| Document | Audience | Purpose |
| --- | --- | --- |
| [Engineer Guide](docs/DEPLOYMENT_ENGINEER_GUIDE.md) | Developer / Deployment Engineer | Build, install, update, license, admin recovery, troubleshooting |
| [Client Guide](docs/PHARMACY_CLIENT_USER_GUIDE.md) | Pharmacy Owner / Staff | All modules, daily workflow, FAQs, best practices |
| [Test Suite](manual_test_suite.md) | QA / Testing Team | 15-module certification test plan with sign-off matrix |

## Quick Start

### Build and Deploy

```bash
mvn clean package -DskipTests

# Lean bundle (installer downloads Java/PostgreSQL if missing)
./deploy/build_release_bundle.sh

# Full bundle (Java + PostgreSQL included, zero internet needed at client)
./deploy/build_release_bundle.sh --with-runtime
```

### Install On Client (One Click)

```
Windows:  double-click install_client.bat
macOS:    double-click install_client.command
```

The installer automatically:
- Detects or installs Java 17
- Detects or installs PostgreSQL
- Creates the database
- Sets environment variables
- Creates desktop shortcuts
- Installs the application

### Update Existing Client

```
1. Send new ArogyaPOS_update.jar to client
2. Client places it in the install folder
3. Windows: run "Update ArogyaPOS" shortcut
   macOS:   run "Update ArogyaPOS.command"
```

## Developer-Only Operations

License generation, license recovery, and admin credential recovery are handled by the developer only. These tools are stripped from the client bundle.

```bash
# Generate license
export AROGYAPOS_LICENSE_PRIVATE_KEY="<key>"
java -cp target/test-classes:target/classes com.saitech.pos.util.LicenseGeneratorUtil

# Recover license
./recover-license.sh

# Reset admin password
./reset-admin.sh
```

See [Engineer Guide](docs/DEPLOYMENT_ENGINEER_GUIDE.md) for full details.

## Run Tests

```bash
mvn test                              # all tests
mvn clean test jacoco:report          # with coverage
```
