# CredaERP Multi-Tenant SaaS Architecture Handbook
**Version:** 1.0.0  
**Date:** 2026-05-30  
**Owner:** Principal Enterprise Software Architect  
**Target Audience:** Architecture Team, Senior Engineers, SRE

---

> [!IMPORTANT]
> **This document describes the future SaaS scaling roadmap.** The current production system is certified for **standalone single-till offline deployment only.** Multi-tenant cloud SaaS deployment requires all architectural upgrades described in this handbook to be implemented and independently audited before go-live.

---

## 1. Current Multi-Tenancy Model

CredaERP already implements a **shared-schema, tenant-ID partitioned** multi-tenancy model. Every table in the database has a `tenant_id INTEGER` column. All queries are scoped with `WHERE tenant_id = ?` enforced via `TenantContext.getCurrentTenantId()`.

### 1.1 Existing Tenant Isolation Controls
| Control | Implementation | Status |
|---|---|---|
| Tenant ID column | Every table | ✅ Implemented |
| Query-level tenant scoping | All DAO methods | ✅ Implemented |
| Tenant-scoped unique constraints | Role names, invoice series | ✅ Implemented |
| Cross-tenant data leakage | No RLS (Row Level Security) | ⚠️ Not yet |
| Tenant context propagation | `TenantContext.getCurrentTenantId()` | ✅ Implemented |
| Tenant-scoped connection pool | Single shared pool | ⚠️ Risk for SaaS |

---

## 2. SaaS Architecture Upgrade Requirements

To evolve from single-tenant offline to multi-tenant cloud SaaS, the following upgrades are required:

### 2.1 PostgreSQL Row-Level Security (RLS)

RLS provides a database-enforced guarantee that no query — even a buggy one that omits `WHERE tenant_id = ?` — can ever leak rows across tenants.

**Implementation:**
```sql
-- Enable RLS on every shared table
ALTER TABLE sales_invoice ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_item ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_ledger ENABLE ROW LEVEL SECURITY;
ALTER TABLE gl_voucher ENABLE ROW LEVEL SECURITY;
-- (repeat for all ~60 tables)

-- Create the tenant isolation policy
CREATE POLICY tenant_isolation ON sales_invoice
  USING (tenant_id = current_setting('app.current_tenant_id')::INTEGER);

-- Application sets the tenant context at connection checkout
-- In DatabaseUtil.getConnection():
conn.prepareStatement("SET LOCAL app.current_tenant_id = ?")
    .setInt(1, TenantContext.getCurrentTenantId())
    .execute();
```

**Effort:** ~5 days for all tables + integration tests to verify no cross-tenant leakage.

### 2.2 Per-Tenant Connection Pool Isolation

The current HikariCP pool is shared across all tenants. In a high-volume SaaS deployment, a single tenant running a large report can exhaust the pool for all others.

**Upgrade Path:**
```java
// Replace single shared pool with per-tenant pool map
// HikariPoolManager.java (NEW)
private static final Map<Integer, HikariDataSource> tenantPools = new ConcurrentHashMap<>();

public static Connection getConnectionForTenant(int tenantId) {
    return tenantPools
        .computeIfAbsent(tenantId, id -> createPool(id, TENANT_POOL_SIZE))
        .getConnection();
}

// Configuration per tenant:
// - maximumPoolSize: 5 (small tenants) to 20 (enterprise tenants)
// - Based on subscription tier
```

**Effort:** ~7 days including load testing.

### 2.3 Audit Hash Chain Forking Under Concurrency

The current hash chain uses `FOR UPDATE SKIP LOCKED` to prevent concurrent writes. Under true multi-terminal SaaS (multiple cashiers writing simultaneously), this strategy can create chain forks.

**Upgrade Path:**
1. Switch to a **per-tenant hash chain** — each tenant has an independent, isolated audit chain.
2. Use a dedicated `audit_sequence` table per tenant with a strict `SERIALIZABLE` isolation level for hash chain writes.
3. Alternatively, adopt an **append-only event log** with Merkle tree batch hashing for high-throughput scenarios.

### 2.4 Partitioning for 10M+ Row Scale

For SaaS deployments serving hundreds of pharmacy clients, tables such as `sales_invoice` and `inventory_ledger` will grow beyond 10 million rows per year. PostgreSQL declarative table partitioning by `tenant_id` and `invoice_date` is required.

**Implementation:**
```sql
-- Convert sales_invoice to a partitioned table
-- WARNING: Requires a zero-downtime migration strategy (pg_repack or logical replication)

CREATE TABLE sales_invoice_partitioned (
    LIKE sales_invoice INCLUDING ALL
) PARTITION BY RANGE (invoice_date);

-- Create yearly partitions
CREATE TABLE sales_invoice_2025
  PARTITION OF sales_invoice_partitioned
  FOR VALUES FROM ('2025-04-01') TO ('2026-03-31');

CREATE TABLE sales_invoice_2026
  PARTITION OF sales_invoice_partitioned
  FOR VALUES FROM ('2026-04-01') TO ('2027-03-31');

-- Attach existing data (zero-downtime via logical replication)
```

**Benefit:** Queries scoped to a date range (GSTR-1 monthly) will scan only the relevant partition, reducing query time by 90%+ on large datasets.

### 2.5 Multi-Branch Architecture

The current system supports a single location per tenant. Multi-branch pharmacy chains require:

```sql
-- Add branch dimension to the data model
ALTER TABLE sales_invoice ADD COLUMN branch_id INTEGER REFERENCES branch(id);
ALTER TABLE inventory_ledger ADD COLUMN branch_id INTEGER REFERENCES branch(id);
ALTER TABLE gl_voucher ADD COLUMN branch_id INTEGER REFERENCES branch(id);

-- Branch master table
CREATE TABLE branch (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL REFERENCES tenant(id),
    branch_name VARCHAR(100) NOT NULL,
    branch_code VARCHAR(20) NOT NULL,
    address TEXT,
    gstin VARCHAR(15),
    drug_license_no VARCHAR(50),
    UNIQUE (tenant_id, branch_code)
);
```

**Controller and DAO changes:** All DAO insert and select methods must be extended to accept and filter by `branch_id`.

---

## 3. SaaS Infrastructure Architecture

### 3.1 Target Cloud Deployment Architecture

```
                    ┌──────────────────────────────────┐
                    │     Load Balancer (HTTPS/443)    │
                    └───────────────┬──────────────────┘
                                    │
              ┌─────────────────────┼──────────────────────┐
              ▼                     ▼                       ▼
   ┌──────────────────┐  ┌──────────────────┐  ┌──────────────────┐
   │  CredaERP App   │  │  CredaERP App   │  │  CredaERP App   │
   │  Instance 1      │  │  Instance 2      │  │  Instance 3      │
   │  (JVM 25)        │  │  (JVM 25)        │  │  (JVM 25)        │
   └────────┬─────────┘  └────────┬─────────┘  └────────┬─────────┘
            │                     │                       │
            └─────────────────────┼───────────────────────┘
                                  │ HikariCP (Per-Tenant Pools)
                                  ▼
              ┌───────────────────────────────────────────────┐
              │          PostgreSQL Primary (Write)           │
              │  RLS · Partitioning · Immutability Triggers   │
              └──────────────────────┬────────────────────────┘
                                     │ Streaming Replication
                        ┌────────────┴───────────┐
                        ▼                         ▼
            ┌─────────────────────┐   ┌─────────────────────┐
            │ PostgreSQL Standby  │   │  pgBackRest Archive  │
            │ (Read Replica)      │   │  (PITR + WAL Store)  │
            └─────────────────────┘   └─────────────────────┘
```

### 3.2 Streaming Replication Setup (Primary → Standby)
```sql
-- On Primary: postgresql.conf
wal_level = replica
max_wal_senders = 5
wal_keep_size = 1GB

-- Create replication user
CREATE ROLE replicator WITH REPLICATION LOGIN PASSWORD 'strong_password';

-- pg_hba.conf on Primary
host replication replicator standby_ip/32 scram-sha-256
```

```bash
# On Standby: create base backup
pg_basebackup -h primary_ip -U replicator \
  -D /var/lib/postgresql/17/main \
  --wal-method=stream -P

# postgresql.conf on Standby
primary_conninfo = 'host=primary_ip user=replicator password=strong_password'
hot_standby = on
```

### 3.3 Automated Failover (pgBouncer + Patroni)
For automated leader election and failover:
```yaml
# patroni.yml (simplified)
scope: credaerp_pos_cluster
name: primary_node

bootstrap:
  dcs:
    ttl: 30
    loop_wait: 10
    retry_timeout: 10
    maximum_lag_on_failover: 1048576   # 1 MB max replication lag

postgresql:
  parameters:
    wal_level: replica
    max_wal_senders: 5
    max_replication_slots: 5
```

---

## 4. Concurrency Hardening for Multi-Till Deployments

The current FIFO batch deduction (`WHERE quantity >= ? ... LIMIT 1`) is safe for single-till. For multi-till SaaS with concurrent cashiers, additional protection is needed:

### 4.1 Pessimistic Row Locking for Batch Deduction
```sql
-- Current (safe for single-till)
UPDATE item_batch
SET quantity = quantity - ?
WHERE id = (
    SELECT id FROM item_batch
    WHERE item_id = ? AND quantity >= ? AND tenant_id = ?
    ORDER BY id LIMIT 1
)
AND quantity >= ?;

-- Multi-till hardened (add FOR UPDATE SKIP LOCKED)
UPDATE item_batch
SET quantity = quantity - ?
WHERE id = (
    SELECT id FROM item_batch
    WHERE item_id = ? AND quantity >= ? AND tenant_id = ?
    ORDER BY expiry_date ASC, id ASC
    LIMIT 1
    FOR UPDATE SKIP LOCKED    -- Skip batches locked by concurrent cashiers
)
AND quantity >= ?;
```

### 4.2 Command Idempotency for Network Retry Safety
In a networked SaaS environment, network timeouts can cause a client to retry a request that already committed on the server — resulting in duplicate invoices.

**Fix:** Add a `command_idempotency_ledger` table:
```sql
CREATE TABLE command_idempotency_ledger (
    command_id UUID PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    result_entity_id BIGINT,    -- Invoice ID of the committed result
    result_type VARCHAR(50),
    created_at TIMESTAMP DEFAULT NOW()
);
```

```java
// In SaleService.processSale():
UUID commandId = request.getCommandId();  // Client sends a unique UUID per attempt
if (idempotencyDAO.exists(commandId)) {
    return idempotencyDAO.getResult(commandId);  // Return cached result
}
// ... process sale ...
idempotencyDAO.record(commandId, invoiceId, "SALE");
```

---

## 5. SaaS Go-Live Prerequisites

Before CredaERP can be deployed as a multi-tenant SaaS:

| # | Requirement | Effort |
|---|---|---|
| 1 | PostgreSQL RLS on all 60+ tables | 5 days |
| 2 | Per-tenant connection pool isolation | 7 days |
| 3 | Streaming replication + Patroni failover | 5 days |
| 4 | Multi-branch `branch_id` data model | 10 days |
| 5 | Declarative table partitioning (pg_repack) | 7 days |
| 6 | Concurrency-safe FIFO with `FOR UPDATE SKIP LOCKED` | 3 days |
| 7 | Command idempotency ledger | 3 days |
| 8 | Per-tenant audit hash chain isolation | 4 days |
| 9 | Independent security re-audit of RLS | 5 days |
| 10 | Load/soak testing at 100 concurrent tenants | 7 days |
| **Total** | | **~56 person-days** |

This work should be tracked as a dedicated **SaaS Readiness Epic** in the engineering backlog with its own go-live certification audit before any cloud deployment.
