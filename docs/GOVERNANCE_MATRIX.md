# CredaERP Documentation Governance & Classification Matrix
**Version:** 1.0.0  
**Effective Date:** May 30, 2026  
**Owner:** Principal Enterprise Software Architect & Documentation Governance Board

---

## 1. Documentation Classification & Status Matrix

To ensure that the documentation system remains highly reliable and maintainable, all documents are classified and governed under a formal status matrix. Any document not listed in the "Authoritative Latest" hierarchy is considered unverified or legacy.

### 1.1 Actions Executed in Current Restructure

| Document Name | Legacy / Current Path | Classification | Execution Detail |
|---|---|---|---|
| `AUDIT_REPORT.md` | Root `/` | **DELETED** | Obsolete system analysis. Replaced by `CREDAERP_POS_GO_LIVE_CERTIFICATION_2026-05-30.md`. |
| `ENGINEERING_IMPLEMENTATION_PLAN.md` | Root `/` | **DELETED** | Completed implementation roadmap for GST compliance. |
| `DEPLOYMENT_ENGINEER_GUIDE.md` | `docs/` | **DELETED** | Merged and expanded into `ENGINEERING_HANDBOOK.md` and `DEPLOYMENT_SOP.md`. |
| `PHARMACY_CLIENT_USER_GUIDE.md` | `docs/` | **DELETED** | Replaced by the comprehensive and non-technical `CLIENT_USER_MANUAL.md`. |
| `CREDAERP_POS_GO_LIVE_CERTIFICATION_2026-05-30.md` | `docs/` | **KEEP (Authoritative)** | Active, fully certified go-live report. |

---

## 2. Final Authoritative Documentation Hierarchy

The documentation suite is structured into clear tiers depending on the target audience:

```
docs/
├── CREDAERP_POS_GO_LIVE_CERTIFICATION_2026-05-30.md
├── GOVERNANCE_MATRIX.md                           <-- (This Document)
├── TIER 1: Engineering & Architecture
│   ├── ENGINEERING_HANDBOOK.md                    (Architecture, setup, and core design)
│   ├── KNOWLEDGE_TRANSFER.md                      (Onboarding and coding patterns)
│   └── MULTI_TENANT_SAAS.md                       (Future SaaS scale and isolation specs)
├── TIER 2: Deployment & Operations
│   ├── DEPLOYMENT_SOP.md                          (Sizing, step-by-step install, and setup)
│   ├── PRODUCTION_OPERATIONS.md                   (Autovacuum, reindexing, partitions)
│   └── HA_DR_RUNBOOK.md                           (Backup runbooks, standby, replication)
├── TIER 3: Security & Monitoring
│   ├── SECURITY_HARDENING.md                      (RBAC, triggers, audit hash chains)
│   ├── MONITORING_ALERTING.md                     (Health check SQL queries, alerting)
│   └── BACKUP_PITR.md                             (pgBackRest and Point-in-Time Recovery)
└── TIER 4: Operations & Support
    ├── CLIENT_USER_MANUAL.md                      (Owner/Accountant non-technical manual)
    └── TROUBLESHOOTING_GUIDE.md                   (18 critical support recovery manuals)
```

---

## 3. Versioning Strategy

All documentation in `docs/` must follow **Semantic Documentation Versioning (DocVer)**:
- **Major Version (X.0.0):** Incremented when there are major architectural changes, software framework migrations (e.g., upgrading JDK/PostgreSQL), or new statutory regulatory compliance overhauls.
- **Minor Version (0.Y.0):** Incremented when new features are added, new operational procedures are introduced, or existing workflows are updated.
- **Patch Version (0.0.Z):** Incremented for minor clarifications, typo fixes, or link updates.

Every document must contain a metadata block at the top indicating its version, date, and owner.

---

## 4. Document Ownership & Change Approval Workflow

To prevent ad-hoc, conflicting, or dangerous instructions from entering the documentation ecosystem, all changes must undergo a formal approval process.

### 4.1 Owner Definitions

| Document / Path | Primary Owner | Secondary Owner / Approver |
|---|---|---|
| `docs/TIER 1/*` | Principal Enterprise Software Architect | Technical Lead |
| `docs/TIER 2/*` | Enterprise DevOps / Release Engineer | Senior Database Administrator (DBA) |
| `docs/TIER 3/*` | Security Architect | SRE Lead |
| `docs/TIER 4/*` | Product Manager | Support / Training Lead |

### 4.2 Change Approval Workflow

```mermaid
graph TD
    A[Proposed Documentation Edit] --> B{Does it change commands/SOPs?}
    B -- Yes --> C[DevOps/DBA Technical Review]
    B -- No --> D[Editor Review]
    C --> E{Passes Safety Checks?}
    E -- No --> F[Reject & Request Revision]
    E -- Yes --> G[Architecture Lead Approval]
    D --> G
    G --> H[Merge into Main Branch]
    H --> I[Update DocVer Version Number]
```

1. **Submission:** A pull request (PR) must be opened for any documentation change.
2. **Review:** The designated owner must review the PR to verify that all commands and configurations are production-safe, secure, and compliant.
3. **Validation:** For deployment or operational changes, commands must be dry-run in a staging sandbox environment.
4. **Approval:** A minimum of one peer approval from the primary owner is mandatory for merging.
5. **Post-Merge:** The `DocVer` number is bumped in the document's header.

---

## 5. Release-Linked Documentation Governance

Documentation is a first-class citizen of the release pipeline. No release branch is cleared for production go-live without accompanying documentation updates:

- **Flyway Migrations:** Any new Flyway migration script must be documented in both the `ENGINEERING_HANDBOOK.md` (database section) and `PRODUCTION_OPERATIONS.md` if maintenance operations are impacted.
- **Statutory Compliances (GST/CDSCO):** Any changes to tax calculations, HSN parsing, or Schedule registers must be updated in `ENGINEERING_HANDBOOK.md` and explained operationally in `CLIENT_USER_MANUAL.md`.
- **Properties Changes:** New configuration keys in `config.properties` must be added to `DEPLOYMENT_SOP.md`.
