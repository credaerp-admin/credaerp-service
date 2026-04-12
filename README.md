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

## Deployment Model

- Single-counter local desktop deployment
- Local PostgreSQL database
- Desktop-launcher startup
- One-click install and one-click update
- Application code replacement without touching live data

## Documentation

| Document | Audience | Purpose |
| --- | --- | --- |
| [Engineer Guide](docs/DEPLOYMENT_ENGINEER_GUIDE.md) | Developer / Deployment Engineer | Build, install, update, license, admin recovery, troubleshooting |
| [Client Guide](docs/PHARMACY_CLIENT_USER_GUIDE.md) | Pharmacy Owner / Staff | Modules, daily workflow, FAQs, best practices |
| [Test Suite](manual_test_suite.md) | QA / Testing Team | 15-module certification test plan with sign-off matrix |

## Quick Start

### Build Release Bundle
```bash
mvn clean package -DskipTests
./deploy/build_release_bundle.sh       # macOS/Linux
deploy\build_release_bundle.bat        # Windows
```

### Install On Client
```
Windows:  install_client.bat
macOS:    install_client.command
```

### Update Existing Client
```
Windows:  place ArogyaPOS_update.jar → run "Update ArogyaPOS"
macOS:    place ArogyaPOS_update.jar → run "Update ArogyaPOS.command"
```

## Developer-Only Operations

License generation, license recovery, and admin credential recovery are handled by the developer only. These tools are intentionally stripped from the client bundle.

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
