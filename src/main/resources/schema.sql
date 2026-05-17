-- Tillio Multi-Vertical Retail POS Schema (PostgreSQL)
-- Idempotent script for automated environment setup
-- Supports: Pharmacy, Clothing, Grocery, Electronics, Hardware, General Retail

-- ======================================================
-- 1. EXTENSIONS & FUNCTIONS
-- ======================================================
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ======================================================
-- 1.5 INTEGRITY TRIGGERS
-- ======================================================

-- Trigger to ensure invoice total consistency (Tally-grade integrity)
CREATE OR REPLACE FUNCTION fn_validate_invoice_total()
RETURNS TRIGGER AS $$
DECLARE
    sum_items DECIMAL(18,2);
    invoice_id INT;
    t_id INT;
    invoice_net DECIMAL(18,2);
    r_off DECIMAL(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        invoice_id := OLD.sales_id;
        t_id := OLD.tenant_id;
    ELSE
        invoice_id := NEW.sales_id;
        t_id := NEW.tenant_id;
    END IF;

    SELECT net_amount, COALESCE(round_off, 0) INTO invoice_net, r_off FROM sales_invoice WHERE id = invoice_id AND tenant_id = t_id;
    -- If invoice is cancelled, we might skip this check or ensure it still balances.
    -- But usually, cancelled invoices have their items restored, not deleted.
    
    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items FROM sales_item WHERE sales_id = invoice_id AND tenant_id = t_id;

    IF invoice_net IS NOT NULL AND ABS((sum_items + r_off) - invoice_net) > 0.1 THEN
        RAISE EXCEPTION 'Financial Integrity Violation: Invoice % total mismatch. Items sum (%) + Rounding (%) vs Invoice net (%)', invoice_id, sum_items, r_off, invoice_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_invoice_total_items ON sales_item;
CREATE CONSTRAINT TRIGGER trg_validate_invoice_total_items
AFTER INSERT OR UPDATE OR DELETE ON sales_item
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_validate_invoice_total();

-- ======================================================
-- 2. MASTER / LOOKUP TABLES (Dependencies for other tables)
-- ======================================================

-- Roles
CREATE TABLE IF NOT EXISTS role (
    id SERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(200),
    tenant_id INTEGER DEFAULT 1
);

-- Drug Schedule (Regulatory Compliance)
CREATE TABLE IF NOT EXISTS drug_schedule (
    id SERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE, -- H, H1, X, G, Narcotics
    description TEXT,
    warning_message TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Tax Master
CREATE TABLE IF NOT EXISTS tax (
    id SERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    percentage DECIMAL(5,2) NOT NULL,
    tax_type VARCHAR(20) DEFAULT 'TAXABLE',
    is_default BOOLEAN DEFAULT false,
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Unit Master
CREATE TABLE IF NOT EXISTS unit (
    id SERIAL PRIMARY KEY,
    unit_code VARCHAR(20),
    name VARCHAR(50) NOT NULL,
    symbol VARCHAR(10),
    short_name VARCHAR(10),
    description TEXT,
    is_loose_unit BOOLEAN DEFAULT false,
    is_packing_unit BOOLEAN DEFAULT false,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Brand Master
CREATE TABLE IF NOT EXISTS brand (
    id SERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Manufacturer Master
CREATE TABLE IF NOT EXISTS manufacturer (
    id SERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    contact_person VARCHAR(100),
    phone VARCHAR(20),
    email VARCHAR(100),
    address TEXT,
    gst_no VARCHAR(50),
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Category Master (Self-Referencing)
CREATE TABLE IF NOT EXISTS category (
    id SERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    parent_id INTEGER REFERENCES category(id),
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Generic Content / Salt Composition
CREATE TABLE IF NOT EXISTS generic_content (
    id SERIAL PRIMARY KEY,
    name VARCHAR(500) NOT NULL,
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Rack Master (Store Store Location)
CREATE TABLE IF NOT EXISTS rack (
    id SERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    location VARCHAR(200),
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Item Group
CREATE TABLE IF NOT EXISTS item_group (
    id SERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Doctor Master
CREATE TABLE IF NOT EXISTS doctor (
    id SERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    registration_no VARCHAR(50),
    specialization VARCHAR(100),
    phone VARCHAR(20),
    email VARCHAR(100),
    address TEXT,
    clinic_name VARCHAR(200),
    hospital VARCHAR(200),
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Invoice Counter
CREATE TABLE IF NOT EXISTS invoice_counter (
    id SERIAL PRIMARY KEY,
    counter_type VARCHAR(20) NOT NULL, -- SALE, PURCHASE, RETURN
    financial_year VARCHAR(10) NOT NULL, -- e.g., '2526' for Apr 2025 - Mar 2026
    last_number INTEGER NOT NULL DEFAULT 0,
    prefix VARCHAR(20) NOT NULL DEFAULT 'SALE-',
    tenant_id INTEGER DEFAULT 1,
    UNIQUE(counter_type, financial_year, tenant_id)
);

-- ======================================================
-- 3. SEED DATA FOR MASTER TABLES
-- ======================================================

-- Default Roles
INSERT INTO role (name, description, tenant_id)
SELECT seed.name, seed.description, 1
FROM (
    VALUES
        ('ADMIN', 'Full system access'),
        ('MANAGER', 'Manager with elevated privileges'),
        ('PHARMACIST', 'Licensed pharmacist with dispensing and inventory access'),
        ('CASHIER', 'Cashier with basic POS access'),
        ('STAFF', 'Limited access for sales and inventory')
) AS seed(name, description)
WHERE NOT EXISTS (
    SELECT 1
    FROM role r
    WHERE r.name = seed.name
);

-- Default Drug Schedules
INSERT INTO drug_schedule (name, description, warning_message, tenant_id)
SELECT seed.name, seed.description, seed.warning_message, 1
FROM (
    VALUES
        ('H', 'Prescription Drugs', 'Schedule H Drug - Warning: To be sold by retail on the prescription of a Registered Medical Practitioner only.'),
        ('H1', 'Restricted Antibiotics', 'Schedule H1 Drug - Warning: Dangerous to take this preparation except in accordance with the medical advice.'),
        ('X', 'Narcotics & Psychotropic', 'Schedule X Drug - Warning: To be sold by retail on the prescription of a Registered Medical Practitioner only. Signature required.'),
        ('G', 'Medical Supervision', 'Schedule G Drug - Warning: It is dangerous to take this preparation except under medical supervision.')
) AS seed(name, description, warning_message)
WHERE NOT EXISTS (
    SELECT 1
    FROM drug_schedule ds
    WHERE ds.tenant_id = 1
      AND ds.name = seed.name
);

-- ======================================================
-- 4. CORE ENTITY TABLES (Users, Customers, Vendors)
-- ======================================================

-- Users
CREATE TABLE IF NOT EXISTS app_user (
    id SERIAL PRIMARY KEY,
    username VARCHAR(50) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    role_id INTEGER REFERENCES role(id),
    email VARCHAR(100),
    phone VARCHAR(20),
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    failed_attempts INTEGER DEFAULT 0,
    locked_until TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Customers
CREATE TABLE IF NOT EXISTS customer (
    id SERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    legal_name VARCHAR(150),
    phone VARCHAR(20),
    email VARCHAR(100),
    address TEXT,
    pincode VARCHAR(10),
    doctor_name VARCHAR(150),
    gst_no VARCHAR(50),
    state_code VARCHAR(2),
    gst_registration_type VARCHAR(30) DEFAULT 'UNREGISTERED',
    opening_balance DECIMAL(12,2) DEFAULT 0,
    credit_limit DECIMAL(10,2) DEFAULT 0,
    credit_balance DECIMAL(10,2) DEFAULT 0.00,
    current_balance DECIMAL(10,2) DEFAULT 0,
    loyalty_points INTEGER DEFAULT 0,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Vendors
CREATE TABLE IF NOT EXISTS vendor (
    id SERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    legal_name VARCHAR(150),
    contact_person VARCHAR(100),
    phone VARCHAR(20) NOT NULL,
    email VARCHAR(100),
    address TEXT,
    gst_no VARCHAR(50),
    state_code VARCHAR(2),
    gst_registration_type VARCHAR(30) DEFAULT 'UNREGISTERED',
    registration_no VARCHAR(50),
    opening_balance DECIMAL(12,2) DEFAULT 0,
    outstanding_balance DECIMAL(12,2) DEFAULT 0,
    credit_limit DECIMAL(12,2) DEFAULT 0,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- ======================================================
-- 5. INVENTORY TABLES
-- ======================================================

-- Item / Medicine
CREATE TABLE IF NOT EXISTS item (
    id SERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    barcode VARCHAR(100),
    generic_name VARCHAR(500),
    hsn_code VARCHAR(50),
    brand_id INTEGER REFERENCES brand(id),
    category_id INTEGER REFERENCES category(id),
    manufacturer_id INTEGER REFERENCES manufacturer(id),
    unit_id INTEGER REFERENCES unit(id),
    tax_id INTEGER REFERENCES tax(id),
    drug_schedule_id INTEGER REFERENCES drug_schedule(id),
    rack_id INTEGER REFERENCES rack(id),
    item_group_id INTEGER REFERENCES item_group(id),
    reorder_level INTEGER DEFAULT 10,
    current_stock INTEGER DEFAULT 0 CHECK (current_stock >= 0),
    mrp DECIMAL(10,2) NOT NULL,
    purchase_rate DECIMAL(10,2) NOT NULL,
    selling_rate DECIMAL(10,2) NOT NULL,
    ratio DECIMAL(10,2) NOT NULL DEFAULT 1.00 CHECK (ratio > 0),
    is_loose_sale BOOLEAN DEFAULT false,
    net_content VARCHAR(50),
    markup_percentage DECIMAL(5,2),
    note TEXT,
    is_prescription_required BOOLEAN DEFAULT false,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Item Variant (Size/Color Matrix for Clothing, Electronics)
-- IMPORTANT: Must be created before sales_item, purchase_item, inventory_ledger which reference it.
CREATE TABLE IF NOT EXISTS item_variant (
    id SERIAL PRIMARY KEY,
    item_id INTEGER REFERENCES item(id) ON DELETE CASCADE,
    sku VARCHAR(100),
    color VARCHAR(50),
    size VARCHAR(50),
    variant_name VARCHAR(100),
    barcode VARCHAR(100),
    mrp DECIMAL(10,2),
    selling_rate DECIMAL(10,2),
    purchase_rate DECIMAL(10,2),
    current_stock INTEGER DEFAULT 0 CHECK (current_stock >= 0),
    reorder_level INTEGER DEFAULT 0,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Item Batch Tracking
CREATE TABLE IF NOT EXISTS item_batch (
    id SERIAL PRIMARY KEY,
    item_id INTEGER REFERENCES item(id) NOT NULL,
    batch_no VARCHAR(100) NOT NULL,
    expiry_date DATE NOT NULL,
    quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    purchase_rate DECIMAL(10,2) NOT NULL,
    mrp DECIMAL(10,2) NOT NULL,
    vendor_id INTEGER REFERENCES vendor(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- ======================================================
-- 6. TRANSACTIONAL TABLES (Sales, Purchases)
-- ======================================================

-- Sales Invoice
CREATE TABLE IF NOT EXISTS sales_invoice (
    id SERIAL PRIMARY KEY,
    invoice_no VARCHAR(50) NOT NULL,
    customer_id INTEGER REFERENCES customer(id),
    doctor_id INTEGER REFERENCES doctor(id),
    doctor_name VARCHAR(150),
    invoice_date TIMESTAMP NOT NULL,
    document_type VARCHAR(30) DEFAULT 'INV',
    supply_type VARCHAR(30) DEFAULT 'B2C',
    place_of_supply_state_code VARCHAR(2),
    is_reverse_charge BOOLEAN DEFAULT FALSE,
    filing_period VARCHAR(7),
    total_amount DECIMAL(12,2) NOT NULL,
    discount_percent DECIMAL(5,2) DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    taxable_amount DECIMAL(12,2) DEFAULT 0,
    tax_amount DECIMAL(12,2) DEFAULT 0,
    cgst_amount DECIMAL(12,2) DEFAULT 0,
    sgst_amount DECIMAL(12,2) DEFAULT 0,
    net_amount DECIMAL(12,2) NOT NULL,
    round_off DECIMAL(12,2) DEFAULT 0,
    payment_mode VARCHAR(50) NOT NULL,
    payment_status VARCHAR(50) DEFAULT 'Paid',
    status VARCHAR(20) DEFAULT 'Active',
    applied_credit_note_no VARCHAR(100),
    applied_credit_amount DECIMAL(12,2) DEFAULT 0,
    reissued_credit_note_no VARCHAR(100),
    reissued_credit_amount DECIMAL(12,2) DEFAULT 0,
    paid_amount DECIMAL(12,2) DEFAULT 0,
    balance_amount DECIMAL(12,2) DEFAULT 0,
    loyalty_points_redeemed INTEGER DEFAULT 0,
    loyalty_amount_redeemed DECIMAL(12,2) DEFAULT 0,
    transaction_id VARCHAR(100),
    terminal_id VARCHAR(100),
    payment_response TEXT,
    notes TEXT,
    created_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sales_invoice_payment (
    id SERIAL PRIMARY KEY,
    sales_invoice_id INTEGER REFERENCES sales_invoice(id) ON DELETE CASCADE,
    line_no INTEGER NOT NULL DEFAULT 1,
    payment_mode VARCHAR(50) NOT NULL,
    amount DECIMAL(12,2) NOT NULL,
    transaction_id VARCHAR(100),
    terminal_id VARCHAR(100),
    payment_response TEXT,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Sales Item Details
CREATE TABLE IF NOT EXISTS sales_item (
    id SERIAL PRIMARY KEY,
    sales_id INTEGER REFERENCES sales_invoice(id) ON DELETE CASCADE,
    item_id INTEGER REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    variant_id INTEGER REFERENCES item_variant(id),
    batch_no VARCHAR(100),
    hsn_code VARCHAR(15),
    expiry_date DATE,
    quantity INTEGER NOT NULL,
    loose_quantity INTEGER DEFAULT 0,
    unit_ratio DECIMAL(10,2) DEFAULT 1,
    rate DECIMAL(10,2) NOT NULL,
    mrp DECIMAL(10,2) DEFAULT 0,
    item_price DECIMAL(10,2) DEFAULT 0,
    purchase_rate DECIMAL(10,2) DEFAULT 0,
    discount_percent DECIMAL(5,2) DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    tax_percent DECIMAL(5,2) DEFAULT 0,
    gst_supply_category VARCHAR(20) DEFAULT 'TAXABLE',
    taxable_value DECIMAL(10,2) DEFAULT 0,
    tax_amount DECIMAL(10,2) DEFAULT 0,
    cgst_amount DECIMAL(10,2) DEFAULT 0,
    sgst_amount DECIMAL(10,2) DEFAULT 0,
    net_amount DECIMAL(10,2) NOT NULL,
    free_quantity INTEGER DEFAULT 0,
    scheme_discount_percent DECIMAL(5,2) DEFAULT 0,
    tenant_id INTEGER DEFAULT 1
);

-- Purchase Invoice
CREATE TABLE IF NOT EXISTS purchase_invoice (
    id SERIAL PRIMARY KEY,
    invoice_no VARCHAR(50) NOT NULL,
    vendor_invoice_no VARCHAR(50),
    vendor_id INTEGER REFERENCES vendor(id),
    invoice_date DATE NOT NULL,
    place_of_supply_state_code VARCHAR(2),
    is_reverse_charge BOOLEAN DEFAULT FALSE,
    filing_period VARCHAR(7),
    total_amount DECIMAL(12,2) NOT NULL,
    discount_percent DECIMAL(5,2) DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    tax_amount DECIMAL(12,2) DEFAULT 0,
    cgst_amount DECIMAL(12,2) DEFAULT 0,
    sgst_amount DECIMAL(12,2) DEFAULT 0,
    igst_amount DECIMAL(12,2) DEFAULT 0,
    other_charges DECIMAL(12,2) DEFAULT 0,
    other_charges_reason TEXT,
    net_amount DECIMAL(12,2) NOT NULL,
    round_off DECIMAL(12,2) DEFAULT 0,
    payment_mode VARCHAR(50),
    payment_status VARCHAR(50) DEFAULT 'Pending',
    paid_amount DECIMAL(12,2) DEFAULT 0,
    balance_amount DECIMAL(12,2) DEFAULT 0,
    notes TEXT,
    created_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Purchase Item Details
CREATE TABLE IF NOT EXISTS purchase_item (
    id SERIAL PRIMARY KEY,
    purchase_id INTEGER REFERENCES purchase_invoice(id) ON DELETE CASCADE,
    item_id INTEGER REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    variant_id INTEGER REFERENCES item_variant(id),
    item_name VARCHAR(200),
    batch_no VARCHAR(100),
    expiry_date DATE,
    quantity INTEGER NOT NULL,
    loose_quantity INTEGER DEFAULT 0,
    free_quantity INTEGER DEFAULT 0,
    unit_ratio DECIMAL(10,2) DEFAULT 1,
    rate DECIMAL(10,2) NOT NULL,
    purchase_rate DECIMAL(10,2) DEFAULT 0,
    mrp DECIMAL(10,2) DEFAULT 0,
    discount_percent DECIMAL(5,2) DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    tax_percent DECIMAL(5,2) DEFAULT 0,
    cgst_amount DECIMAL(10,2) DEFAULT 0,
    sgst_amount DECIMAL(10,2) DEFAULT 0,
    igst_amount DECIMAL(10,2) DEFAULT 0,
    is_interstate BOOLEAN DEFAULT FALSE,
    tax_amount DECIMAL(10,2) DEFAULT 0,
    net_amount DECIMAL(10,2) NOT NULL,
    scheme_discount_percent DECIMAL(5,2) DEFAULT 0,
    tenant_id INTEGER DEFAULT 1
);

-- ======================================================
-- 7. RETURNS & ADJUSTMENTS
-- ======================================================

-- Sales Return
CREATE TABLE IF NOT EXISTS sales_return (
    id SERIAL PRIMARY KEY,
    return_no VARCHAR(50) NOT NULL,
    sales_id INTEGER REFERENCES sales_invoice(id),
    return_date TIMESTAMP NOT NULL,
    total_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    tax_amount DECIMAL(12,2) DEFAULT 0,
    cgst_amount DECIMAL(12,2) DEFAULT 0,
    sgst_amount DECIMAL(12,2) DEFAULT 0,
    net_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    round_off DECIMAL(12,2) DEFAULT 0,
    reason TEXT,
    redeemable_amount DECIMAL(12,2),
    refund_mode VARCHAR(50), -- CASH, CREDIT_NOTE, UPI
    refund_amount DECIMAL(12,2),
    credit_status VARCHAR(20) DEFAULT 'Available',
    created_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Sales Return Item
CREATE TABLE IF NOT EXISTS sales_return_item (
    id SERIAL PRIMARY KEY,
    return_id INTEGER REFERENCES sales_return(id) ON DELETE CASCADE,
    sales_item_id INTEGER,
    variant_id INTEGER REFERENCES item_variant(id),
    item_id INTEGER REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    batch_no VARCHAR(100),
    quantity INTEGER NOT NULL,
    loose_quantity INTEGER DEFAULT 0,
    unit_ratio DECIMAL(10,2) DEFAULT 1,
    free_quantity INTEGER DEFAULT 0,
    rate DECIMAL(10,2) NOT NULL DEFAULT 0,
    price DECIMAL(10,2) DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    taxable_value DECIMAL(10,2) DEFAULT 0,
    tax_percent DECIMAL(5,2) DEFAULT 0,
    gst_supply_category VARCHAR(20) DEFAULT 'TAXABLE',
    tax_amount DECIMAL(10,2) DEFAULT 0,
    cgst_amount DECIMAL(10,2) DEFAULT 0,
    sgst_amount DECIMAL(10,2) DEFAULT 0,
    igst_amount DECIMAL(10,2) DEFAULT 0,
    net_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
    tenant_id INTEGER DEFAULT 1
);

-- Purchase Return / Debit Note
CREATE TABLE IF NOT EXISTS purchase_return (
    id SERIAL PRIMARY KEY,
    return_no VARCHAR(50) NOT NULL,
    purchase_id INTEGER REFERENCES purchase_invoice(id),
    vendor_id INTEGER REFERENCES vendor(id),
    return_date TIMESTAMP NOT NULL,
    total_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    tax_amount DECIMAL(12,2) DEFAULT 0,
    cgst_amount DECIMAL(12,2) DEFAULT 0,
    sgst_amount DECIMAL(12,2) DEFAULT 0,
    igst_amount DECIMAL(12,2) DEFAULT 0,
    net_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    round_off DECIMAL(12,2) DEFAULT 0,
    document_type VARCHAR(30) NOT NULL DEFAULT 'Purchase Return',
    issue_type VARCHAR(50),
    claim_status VARCHAR(30) DEFAULT 'Processed',
    reason TEXT,
    inventory_updated BOOLEAN DEFAULT TRUE,
    financial_impact_applied BOOLEAN DEFAULT FALSE,
    created_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Purchase Return Item
CREATE TABLE IF NOT EXISTS purchase_return_item (
    id SERIAL PRIMARY KEY,
    return_id INTEGER REFERENCES purchase_return(id) ON DELETE CASCADE,
    purchase_item_id INTEGER,
    variant_id INTEGER REFERENCES item_variant(id),
    item_id INTEGER REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    batch_no VARCHAR(100),
    quantity INTEGER NOT NULL,
    loose_quantity INTEGER DEFAULT 0,
    unit_ratio DECIMAL(10,2) DEFAULT 1,
    free_quantity INTEGER DEFAULT 0,
    rate DECIMAL(10,2) NOT NULL DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    taxable_value DECIMAL(10,2) DEFAULT 0,
    tax_percent DECIMAL(5,2) DEFAULT 0,
    tax_amount DECIMAL(10,2) DEFAULT 0,
    cgst_amount DECIMAL(10,2) DEFAULT 0,
    sgst_amount DECIMAL(10,2) DEFAULT 0,
    igst_amount DECIMAL(10,2) DEFAULT 0,
    net_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
    tenant_id INTEGER DEFAULT 1
);

-- Stock Adjustment Log
CREATE TABLE IF NOT EXISTS stock_adjustment_log (
    id SERIAL PRIMARY KEY,
    batch_id INTEGER REFERENCES item_batch(id),
    variant_id INTEGER REFERENCES item_variant(id),
    item_id INTEGER REFERENCES item(id),
    old_quantity INTEGER NOT NULL,
    new_quantity INTEGER NOT NULL,
    difference INTEGER NOT NULL,
    reason TEXT,
    reference VARCHAR(100),
    adjusted_by INTEGER REFERENCES app_user(id),
    adjustment_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    tenant_id INTEGER DEFAULT 1
);

-- ======================================================
-- 8. MANAGEMENT & REGULATORY TABLES
-- ======================================================

-- Vendor Payments
CREATE TABLE IF NOT EXISTS vendor_payment (
    id SERIAL PRIMARY KEY,
    vendor_id INTEGER REFERENCES vendor(id),
    payment_date DATE NOT NULL,
    amount DECIMAL(12,2) NOT NULL,
    payment_mode VARCHAR(50) NOT NULL,
    notes TEXT,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Customer Payments / Receipts
CREATE TABLE IF NOT EXISTS customer_payment (
    id SERIAL PRIMARY KEY,
    receipt_no VARCHAR(50),
    customer_id INTEGER REFERENCES customer(id),
    sales_invoice_id INTEGER REFERENCES sales_invoice(id),
    payment_date DATE NOT NULL,
    amount DECIMAL(12,2) NOT NULL,
    payment_mode VARCHAR(50) NOT NULL,
    notes TEXT,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Shortage Tracking
CREATE TABLE IF NOT EXISTS shortage (
    id SERIAL PRIMARY KEY,
    item_id INTEGER REFERENCES item(id),
    requested_qty INTEGER DEFAULT 1,
    fulfilled_qty INTEGER DEFAULT 0,
    vendor_id INTEGER REFERENCES vendor(id),
    order_ref VARCHAR(50),
    ordered_at TIMESTAMP,
    fulfilled_at TIMESTAMP,
    fulfilled_purchase_invoice_id INTEGER REFERENCES purchase_invoice(id),
    status VARCHAR(30) DEFAULT 'Pending', -- Pending, Ordered, Partially Fulfilled, Fulfilled
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS held_sale (
    id SERIAL PRIMARY KEY,
    hold_no VARCHAR(50) NOT NULL,
    customer_id INTEGER REFERENCES customer(id),
    customer_name VARCHAR(255),
    customer_phone VARCHAR(20),
    doctor_name VARCHAR(255),
    payment_mode VARCHAR(30) DEFAULT 'Cash',
    applied_credit_note_no VARCHAR(50),
    applied_credit_amount DECIMAL(12,2) DEFAULT 0,
    item_count INTEGER DEFAULT 0,
    total_amount DECIMAL(12,2) DEFAULT 0,
    notes TEXT,
    created_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    held_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (hold_no, tenant_id)
);

CREATE TABLE IF NOT EXISTS held_sale_item (
    id SERIAL PRIMARY KEY,
    held_sale_id INTEGER REFERENCES held_sale(id) ON DELETE CASCADE,
    variant_id INTEGER REFERENCES item_variant(id),
    item_id INTEGER REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    item_name VARCHAR(255) NOT NULL,
    generic_name VARCHAR(500),
    batch_no VARCHAR(100),
    hsn_code VARCHAR(50),
    expiry_date DATE,
    quantity INTEGER NOT NULL DEFAULT 1,
    loose_quantity INTEGER DEFAULT 0,
    unit_ratio DECIMAL(10,2) DEFAULT 1,
    is_loose BOOLEAN DEFAULT FALSE,
    free_quantity INTEGER DEFAULT 0,
    mrp DECIMAL(10,2) DEFAULT 0,
    item_price DECIMAL(10,2) DEFAULT 0,
    discount_percent DECIMAL(10,2) DEFAULT 0,
    discount_amount DECIMAL(10,2) DEFAULT 0,
    taxable_value DECIMAL(12,2) DEFAULT 0,
    tax_percent DECIMAL(10,2) DEFAULT 0,
    cgst_amount DECIMAL(10,2) DEFAULT 0,
    sgst_amount DECIMAL(10,2) DEFAULT 0,
    tax_amount DECIMAL(10,2) DEFAULT 0,
    net_amount DECIMAL(12,2) DEFAULT 0,
    purchase_rate DECIMAL(10,2) DEFAULT 0,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS held_sale_payment (
    id SERIAL PRIMARY KEY,
    held_sale_id INTEGER REFERENCES held_sale(id) ON DELETE CASCADE,
    line_no INTEGER NOT NULL DEFAULT 1,
    payment_mode VARCHAR(50) NOT NULL,
    amount DECIMAL(12,2) NOT NULL,
    transaction_id VARCHAR(100),
    terminal_id VARCHAR(100),
    payment_response TEXT,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Audit Log
CREATE TABLE IF NOT EXISTS audit_log (
    id BIGSERIAL PRIMARY KEY,
    table_name VARCHAR(100) NOT NULL,
    record_id INTEGER,
    action VARCHAR(20) NOT NULL, -- INSERT, UPDATE, DELETE, LOGIN, LOGOUT
    old_values JSONB,
    new_values JSONB,
    description TEXT,
    user_id INTEGER REFERENCES app_user(id),
    username VARCHAR(50),
    ip_address VARCHAR(50),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Audit Log Archive
CREATE TABLE IF NOT EXISTS audit_log_archive (
    id BIGINT PRIMARY KEY,
    table_name VARCHAR(100) NOT NULL,
    record_id INTEGER,
    action VARCHAR(20) NOT NULL,
    old_values JSONB,
    new_values JSONB,
    description TEXT,
    user_id INTEGER,
    username VARCHAR(50),
    ip_address VARCHAR(50),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP
);

-- Strict Stock Ledger for tracking all inventory movements
CREATE TABLE IF NOT EXISTS inventory_ledger (
    id BIGSERIAL PRIMARY KEY,
    item_id INTEGER NOT NULL REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    variant_id INTEGER REFERENCES item_variant(id),
    batch_no VARCHAR(100),
    transaction_type VARCHAR(50) NOT NULL, -- SALE, PURCHASE, SALE_RETURN, PURCHASE_RETURN, ADJUSTMENT, EXPIRY
    reference_no VARCHAR(100), -- Invoice No, Return No, etc.
    quantity_change INTEGER NOT NULL,
    user_id INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inventory_ledger_archive (
    id BIGINT PRIMARY KEY,
    item_id INTEGER NOT NULL REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    variant_id INTEGER REFERENCES item_variant(id),
    batch_no VARCHAR(100),
    transaction_type VARCHAR(50) NOT NULL,
    reference_no VARCHAR(100),
    quantity_change INTEGER NOT NULL,
    user_id INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP
);

-- Day Closure / Shift Reconciliation
CREATE TABLE IF NOT EXISTS day_closure (
    id SERIAL PRIMARY KEY,
    closure_date DATE NOT NULL,
    closed_by INTEGER REFERENCES app_user(id),
    closed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    opening_balance DECIMAL(12,2) DEFAULT 0,
    system_cash DECIMAL(12,2) DEFAULT 0,
    system_upi DECIMAL(12,2) DEFAULT 0,
    system_card DECIMAL(12,2) DEFAULT 0,
    system_total_expected DECIMAL(12,2) DEFAULT 0,
    actual_cash_counted DECIMAL(12,2) DEFAULT 0,
    cash_short_excess DECIMAL(12,2) DEFAULT 0,
    notes TEXT,
    status VARCHAR(20) DEFAULT 'Closed',
    opened_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    tenant_id INTEGER DEFAULT 1
);
CREATE INDEX IF NOT EXISTS idx_day_closure_tenant_date ON day_closure(tenant_id, closure_date);

-- PERFORMANCE INDEXES (Audit Hardening)
CREATE INDEX IF NOT EXISTS idx_item_search_trgm ON item USING gin (name gin_trgm_ops, generic_name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_tenant_active ON item(tenant_id, is_active);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_date_tenant ON sales_invoice(invoice_date, tenant_id);
CREATE INDEX IF NOT EXISTS idx_sales_payment_mode_date ON sales_invoice_payment(payment_mode, created_at, tenant_id);
CREATE INDEX IF NOT EXISTS idx_inventory_ledger_item_date ON inventory_ledger(item_id, created_at, tenant_id);
CREATE INDEX IF NOT EXISTS idx_audit_log_record_table ON audit_log(table_name, record_id, tenant_id);

-- Narcotics Register (Schedule X Tracking)
CREATE TABLE IF NOT EXISTS narcotics_register (
    id SERIAL PRIMARY KEY,
    sale_invoice_id INTEGER REFERENCES sales_invoice(id),
    item_id INTEGER REFERENCES item(id),
    item_name VARCHAR(200),
    batch_no VARCHAR(100),
    quantity INTEGER NOT NULL,
    customer_id INTEGER REFERENCES customer(id),
    customer_name VARCHAR(100),
    customer_address TEXT,
    doctor_name VARCHAR(150) NOT NULL,
    doctor_registration_no VARCHAR(50),
    doctor_address TEXT,
    prescription_date DATE,
    dispensed_by INTEGER REFERENCES app_user(id),
    dispensed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    notes TEXT,
    record_status VARCHAR(20) DEFAULT 'Active',
    voided_at TIMESTAMP,
    void_reason TEXT,
    tenant_id INTEGER DEFAULT 1
);

CREATE TABLE IF NOT EXISTS h1_dispensing_register (
    id SERIAL PRIMARY KEY,
    sale_invoice_id INTEGER REFERENCES sales_invoice(id),
    item_id INTEGER REFERENCES item(id),
    item_name VARCHAR(200) NOT NULL,
    batch_no VARCHAR(100),
    quantity INTEGER NOT NULL,
    customer_id INTEGER REFERENCES customer(id),
    customer_name VARCHAR(150),
    customer_phone VARCHAR(20),
    customer_address TEXT,
    doctor_name VARCHAR(150),
    doctor_registration_no VARCHAR(50),
    doctor_address TEXT,
    dispensed_by INTEGER REFERENCES app_user(id),
    dispensed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    notes TEXT,
    record_status VARCHAR(20) DEFAULT 'Active',
    voided_at TIMESTAMP,
    void_reason TEXT,
    tenant_id INTEGER DEFAULT 1
);

-- Backup History
CREATE TABLE IF NOT EXISTS backup_history (
    id SERIAL PRIMARY KEY,
    backup_type VARCHAR(50) DEFAULT 'FULL', -- FULL, INCREMENTAL
    backup_path VARCHAR(500),
    file_size BIGINT,
    status VARCHAR(20) DEFAULT 'SUCCESS', -- SUCCESS, FAILED
    created_by INTEGER REFERENCES app_user(id),
    notes TEXT,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Expiry Return
CREATE TABLE IF NOT EXISTS expiry_return (
    id SERIAL PRIMARY KEY,
    batch_id INTEGER REFERENCES item_batch(id),
    item_id INTEGER REFERENCES item(id),
    quantity INTEGER NOT NULL,
    mrp DECIMAL(10,2) NOT NULL,
    total_value DECIMAL(12,2) NOT NULL,
    vendor_id INTEGER REFERENCES vendor(id),
    credit_note_no VARCHAR(100),
    remarks TEXT,
    returned_by INTEGER REFERENCES app_user(id),
    return_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    tenant_id INTEGER DEFAULT 1
);

-- License Info
CREATE TABLE IF NOT EXISTS license_info (
    id SERIAL PRIMARY KEY,
    license_key TEXT NOT NULL,
    pharmacy_name VARCHAR(200),
    activation_date DATE,
    expiry_date DATE NOT NULL,
    hardware_fingerprint VARCHAR(64),
    license_type VARCHAR(20) DEFAULT 'STANDARD', -- TRIAL, STANDARD, PREMIUM
    max_users INTEGER DEFAULT 5,
    last_validated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    tenant_id INTEGER DEFAULT 1
);

-- Business Profile (Tillio Multi-Vertical)
CREATE TABLE IF NOT EXISTS business_profile (
    id SERIAL PRIMARY KEY,
    vertical VARCHAR(30) NOT NULL DEFAULT 'PHARMACY',
    business_name VARCHAR(200) NOT NULL DEFAULT 'Tillio Store',
    tagline VARCHAR(200),
    icon_emoji VARCHAR(10) DEFAULT '🏪',
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Company Settings
CREATE TABLE IF NOT EXISTS company_settings (
    id SERIAL PRIMARY KEY,
    pharmacy_name VARCHAR(200) NOT NULL DEFAULT 'Tillio Store',
    business_vertical VARCHAR(30) DEFAULT 'PHARMACY',
    address TEXT,
    city VARCHAR(100),
    state VARCHAR(100) DEFAULT 'West Bengal',
    pincode VARCHAR(10),
    phone VARCHAR(20),
    email VARCHAR(100),
    website VARCHAR(200),
    dl_no_1 VARCHAR(100),
    dl_no_2 VARCHAR(100),
    gstin VARCHAR(50),
    fssai VARCHAR(50),
    pan_no VARCHAR(20),
    state_code VARCHAR(5) DEFAULT '19',
    logo_path VARCHAR(500),
    invoice_prefix VARCHAR(20) DEFAULT 'SALE-',
    purchase_prefix VARCHAR(20) DEFAULT 'PUR-',
    return_prefix VARCHAR(20) DEFAULT 'RET-',
    financial_year_start INTEGER DEFAULT 4,
    receipt_footer TEXT DEFAULT 'Thank you for shopping with us!',
    terms_conditions TEXT,
    is_gst_registered BOOLEAN DEFAULT true,
    default_printer_name VARCHAR(255),
    paper_size VARCHAR(50) DEFAULT 'Thermal 80mm',
    print_font_size INTEGER DEFAULT 11,
    is_silent_print BOOLEAN DEFAULT false,
    print_logo BOOLEAN DEFAULT true,
    print_gst BOOLEAN DEFAULT true,
    print_license BOOLEAN DEFAULT true,
    print_doctor BOOLEAN DEFAULT true,
    loyalty_enabled BOOLEAN DEFAULT true,
    loyalty_points_per_100 INTEGER DEFAULT 1,
    loyalty_min_redeem_points INTEGER DEFAULT 100,
    loyalty_value_per_point DECIMAL(10,2) DEFAULT 1.00,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO company_settings (pharmacy_name, address, city, state, pincode, phone, dl_no_1, gstin, fssai)
SELECT 'Tillio Store', '123, Health Street, Sector 5', 'Kolkata', 'West Bengal', '700001', 
        '+91 98765 43210', 'DL No: 20/WB/KOL/2026', 'GSTIN: 19ABCDE1234F1Z5', 'FSSAI: 12818019000000'
WHERE NOT EXISTS (SELECT 1 FROM company_settings);

-- Item Variant (Size/Color Matrix for Clothing, Electronics)
CREATE TABLE IF NOT EXISTS item_variant (
    id SERIAL PRIMARY KEY,
    item_id INTEGER REFERENCES item(id) ON DELETE CASCADE,
    sku VARCHAR(100),
    color VARCHAR(50),
    size VARCHAR(50),
    variant_name VARCHAR(100),
    barcode VARCHAR(100),
    mrp DECIMAL(10,2),
    selling_rate DECIMAL(10,2),
    purchase_rate DECIMAL(10,2),
    current_stock INTEGER DEFAULT 0 CHECK (current_stock >= 0),
    reorder_level INTEGER DEFAULT 0,
    is_active BOOLEAN DEFAULT true,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Financial Year Closure Snapshot
CREATE TABLE IF NOT EXISTS financial_year_closure (
    id SERIAL PRIMARY KEY,
    closure_date DATE NOT NULL,
    financial_year_label VARCHAR(20) NOT NULL,
    item_count INTEGER DEFAULT 0,
    total_quantity INTEGER DEFAULT 0,
    total_cost_value DECIMAL(14,2) DEFAULT 0,
    total_mrp_value DECIMAL(14,2) DEFAULT 0,
    closed_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (closure_date, tenant_id)
);

CREATE TABLE IF NOT EXISTS financial_year_closure_item (
    id SERIAL PRIMARY KEY,
    closure_id INTEGER REFERENCES financial_year_closure(id) ON DELETE CASCADE,
    item_id INTEGER REFERENCES item(id),
    item_name VARCHAR(255) NOT NULL,
    barcode VARCHAR(100),
    quantity INTEGER NOT NULL DEFAULT 0,
    purchase_rate DECIMAL(10,2) DEFAULT 0,
    selling_rate DECIMAL(10,2) DEFAULT 0,
    mrp DECIMAL(10,2) DEFAULT 0,
    cost_value DECIMAL(14,2) DEFAULT 0,
    mrp_value DECIMAL(14,2) DEFAULT 0,
    tenant_id INTEGER DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- ======================================================
-- 9. GST PORTAL IMPORT FOUNDATION
-- ======================================================

CREATE TABLE IF NOT EXISTS gst_filing_period (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    financial_year VARCHAR(10),
    tax_period VARCHAR(7) NOT NULL,
    return_frequency VARCHAR(20) DEFAULT 'MONTHLY',
    gstr1_status VARCHAR(20) DEFAULT 'OPEN',
    gstr3b_status VARCHAR(20) DEFAULT 'OPEN',
    portal_2b_imported_at TIMESTAMP,
    ims_imported_at TIMESTAMP,
    snapshot_locked BOOLEAN DEFAULT FALSE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_gst_filing_period_tenant_period UNIQUE (tenant_id, tax_period)
);

CREATE TABLE IF NOT EXISTS gst_portal_import_batch (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    tax_period VARCHAR(7) NOT NULL,
    import_type VARCHAR(30) NOT NULL,
    source_filename VARCHAR(255),
    source_checksum VARCHAR(128),
    status VARCHAR(20) DEFAULT 'PROCESSING',
    total_rows INTEGER DEFAULT 0,
    imported_rows INTEGER DEFAULT 0,
    error_rows INTEGER DEFAULT 0,
    error_message TEXT,
    imported_by INTEGER REFERENCES app_user(id),
    started_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS gst_portal_purchase_doc (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    batch_id INTEGER REFERENCES gst_portal_import_batch(id) ON DELETE CASCADE,
    tax_period VARCHAR(7) NOT NULL,
    source_type VARCHAR(20) NOT NULL,
    portal_section VARCHAR(30),
    supplier_gstin VARCHAR(20),
    supplier_name VARCHAR(255),
    document_type VARCHAR(20),
    document_number VARCHAR(100),
    document_date DATE,
    pos_state_code VARCHAR(5),
    is_reverse_charge BOOLEAN DEFAULT FALSE,
    taxable_value DECIMAL(14,2) DEFAULT 0,
    cgst_amount DECIMAL(14,2) DEFAULT 0,
    sgst_amount DECIMAL(14,2) DEFAULT 0,
    igst_amount DECIMAL(14,2) DEFAULT 0,
    cess_amount DECIMAL(14,2) DEFAULT 0,
    total_tax DECIMAL(14,2) DEFAULT 0,
    total_value DECIMAL(14,2) DEFAULT 0,
    itc_availability VARCHAR(30),
    ims_action VARCHAR(20),
    raw_payload TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS gst_reconciliation_result (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    tax_period VARCHAR(7) NOT NULL,
    recon_type VARCHAR(20) NOT NULL,
    purchase_invoice_id INTEGER REFERENCES purchase_invoice(id),
    sales_invoice_id INTEGER REFERENCES sales_invoice(id),
    portal_purchase_doc_id BIGINT REFERENCES gst_portal_purchase_doc(id),
    match_key VARCHAR(255),
    status VARCHAR(30) NOT NULL,
    reason_code VARCHAR(50),
    taxable_diff DECIMAL(14,2) DEFAULT 0,
    tax_diff DECIMAL(14,2) DEFAULT 0,
    invoice_value_diff DECIMAL(14,2) DEFAULT 0,
    action_required VARCHAR(50),
    reviewed_by INTEGER REFERENCES app_user(id),
    reviewed_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS gst_reconciliation_action (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    reconciliation_result_id BIGINT REFERENCES gst_reconciliation_result(id) ON DELETE CASCADE,
    action_type VARCHAR(50) NOT NULL,
    action_note TEXT,
    action_by INTEGER REFERENCES app_user(id),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS gst_filing_snapshot (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    tax_period VARCHAR(7) NOT NULL,
    snapshot_type VARCHAR(20) NOT NULL,
    payload JSONB NOT NULL,
    generated_by INTEGER REFERENCES app_user(id),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Manual rows for GSTR-1 amendments / special cases when books data needs explicit corrections.
-- Stored as JSON so we can roundtrip exact Offline Tool / accountant templates without hard-coding every column.
CREATE TABLE IF NOT EXISTS gst_gstr1_manual_row (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    tax_period VARCHAR(7) NOT NULL,
    section VARCHAR(20) NOT NULL,
    source VARCHAR(30) DEFAULT 'MANUAL_IMPORT',
    payload JSONB NOT NULL,
    imported_by INTEGER REFERENCES app_user(id),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- ======================================================
-- 10. VIEWS & INDEXES
-- ======================================================

CREATE OR REPLACE VIEW v_sales_profit AS
SELECT 
    si.invoice_no,
    si.invoice_date,
    s_item.item_id,
    s_item.quantity,
    s_item.rate as selling_price,
    s_item.purchase_rate,
    (s_item.net_amount - (s_item.purchase_rate * s_item.quantity)) as gross_profit
FROM sales_invoice si
JOIN sales_item s_item ON si.id = s_item.sales_id;

CREATE INDEX IF NOT EXISTS idx_audit_log_table ON audit_log(table_name);
CREATE INDEX IF NOT EXISTS idx_audit_log_user ON audit_log(user_id);
CREATE INDEX IF NOT EXISTS idx_audit_log_date ON audit_log(created_at);
CREATE INDEX IF NOT EXISTS idx_narcotics_date ON narcotics_register(dispensed_at);
CREATE INDEX IF NOT EXISTS idx_narcotics_item ON narcotics_register(item_id);
CREATE INDEX IF NOT EXISTS idx_h1_register_tenant_invoice ON h1_dispensing_register(tenant_id, sale_invoice_id);
CREATE INDEX IF NOT EXISTS idx_doctor_tenant_name_lower ON doctor(tenant_id, LOWER(name));

CREATE INDEX IF NOT EXISTS idx_item_tenant ON item(tenant_id);
CREATE INDEX IF NOT EXISTS idx_item_name ON item(name);
CREATE INDEX IF NOT EXISTS idx_item_barcode ON item(barcode);
CREATE UNIQUE INDEX IF NOT EXISTS uq_item_tenant_barcode ON item(tenant_id, barcode) WHERE barcode IS NOT NULL AND barcode <> '';
CREATE INDEX IF NOT EXISTS idx_item_generic ON item(generic_name);
CREATE INDEX IF NOT EXISTS idx_item_active_tenant_barcode ON item(tenant_id, barcode) WHERE is_active = true;
CREATE INDEX IF NOT EXISTS idx_item_active_tenant_barcode_prefix ON item(tenant_id, lower(barcode) text_pattern_ops) WHERE is_active = true AND barcode IS NOT NULL AND barcode <> '';
CREATE INDEX IF NOT EXISTS idx_item_name_trgm ON item USING gin (lower(name) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_generic_trgm ON item USING gin (lower(generic_name) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_barcode_trgm ON item USING gin (lower(barcode) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_active_tenant_name_prefix ON item(tenant_id, lower(name) text_pattern_ops) WHERE is_active = true;
CREATE INDEX IF NOT EXISTS idx_item_active_tenant_generic_prefix ON item(tenant_id, lower(generic_name) text_pattern_ops) WHERE is_active = true AND generic_name IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_item_intelligence_cold_order
    ON item(
        tenant_id,
        (CASE
            WHEN COALESCE(current_stock, 0) <= 0 THEN 0
            WHEN COALESCE(current_stock, 0) <= COALESCE(reorder_level, 0)
                AND COALESCE(reorder_level, 0) > 0 THEN 2
            ELSE 4
        END),
        name
    )
    INCLUDE (id, current_stock, reorder_level)
    WHERE is_active = true;
CREATE INDEX IF NOT EXISTS idx_brand_name_trgm ON brand USING gin (lower(name) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_manufacturer_name_trgm ON manufacturer USING gin (lower(name) gin_trgm_ops);
CREATE UNIQUE INDEX IF NOT EXISTS uq_drug_schedule_tenant_name ON drug_schedule(tenant_id, name);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unit_tenant_code ON unit(tenant_id, unit_code) WHERE unit_code IS NOT NULL AND unit_code <> '';
CREATE UNIQUE INDEX IF NOT EXISTS uq_brand_tenant_name ON brand(tenant_id, name);
CREATE UNIQUE INDEX IF NOT EXISTS uq_manufacturer_tenant_name ON manufacturer(tenant_id, name);
CREATE UNIQUE INDEX IF NOT EXISTS uq_category_tenant_name ON category(tenant_id, name);
CREATE UNIQUE INDEX IF NOT EXISTS uq_generic_content_tenant_name ON generic_content(tenant_id, name);
CREATE UNIQUE INDEX IF NOT EXISTS uq_app_user_tenant_username ON app_user(tenant_id, username);
CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_tenant_phone ON customer(tenant_id, phone) WHERE phone IS NOT NULL AND phone <> '';
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant ON sales_invoice(tenant_id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_date ON sales_invoice(invoice_date);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date ON sales_invoice(tenant_id, invoice_date DESC);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_invoice_no ON sales_invoice(tenant_id, invoice_no);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_filing_period ON sales_invoice(tenant_id, filing_period);
CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_invoice_tenant_invoice_no ON sales_invoice(tenant_id, invoice_no);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant ON purchase_invoice(tenant_id);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_date ON purchase_invoice(invoice_date);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date ON purchase_invoice(tenant_id, invoice_date DESC);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_invoice_no ON purchase_invoice(tenant_id, invoice_no);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_filing_period ON purchase_invoice(tenant_id, filing_period);
CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_invoice_tenant_invoice_no ON purchase_invoice(tenant_id, invoice_no);
CREATE INDEX IF NOT EXISTS idx_gst_filing_period_tenant_period ON gst_filing_period(tenant_id, tax_period);
CREATE INDEX IF NOT EXISTS idx_gst_portal_import_batch_tenant_period ON gst_portal_import_batch(tenant_id, tax_period, import_type, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_gst_portal_purchase_doc_tenant_period ON gst_portal_purchase_doc(tenant_id, tax_period, source_type);
CREATE INDEX IF NOT EXISTS idx_gst_portal_purchase_doc_match_key ON gst_portal_purchase_doc(tenant_id, tax_period, supplier_gstin, document_number);
CREATE INDEX IF NOT EXISTS idx_gst_reconciliation_result_tenant_period_type ON gst_reconciliation_result(tenant_id, tax_period, recon_type);
CREATE INDEX IF NOT EXISTS idx_gst_reconciliation_action_tenant_result ON gst_reconciliation_action(tenant_id, reconciliation_result_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gst_filing_snapshot_tenant_period_type ON gst_filing_snapshot(tenant_id, tax_period, snapshot_type, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gst_gstr1_manual_row_tenant_period_section_created ON gst_gstr1_manual_row(tenant_id, tax_period, section, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_sales_item_sales_tenant ON sales_item(sales_id, tenant_id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_payment_invoice_tenant ON sales_invoice_payment(sales_invoice_id, tenant_id, line_no);
CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_tenant ON purchase_item(purchase_id, tenant_id);
CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_return_no ON sales_return(tenant_id, return_no);
CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_return_tenant_return_no ON sales_return(tenant_id, return_no);
CREATE INDEX IF NOT EXISTS idx_sales_return_item_sales_item_tenant ON sales_return_item(sales_item_id, tenant_id);
CREATE INDEX IF NOT EXISTS idx_vendor_payment_tenant_vendor_date ON vendor_payment(tenant_id, vendor_id, payment_date DESC);
CREATE INDEX IF NOT EXISTS idx_customer_payment_tenant_customer_date ON customer_payment(tenant_id, customer_id, payment_date DESC);
CREATE INDEX IF NOT EXISTS idx_customer_payment_tenant_invoice ON customer_payment(tenant_id, sales_invoice_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_payment_tenant_receipt_no ON customer_payment(tenant_id, receipt_no) WHERE receipt_no IS NOT NULL AND receipt_no <> '';
CREATE INDEX IF NOT EXISTS idx_shortage_tenant_status_created ON shortage(tenant_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_shortage_procurement_tenant_status_ordered
    ON shortage(tenant_id, status, COALESCE(ordered_at, created_at) DESC, id DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_return_tenant_return_no ON purchase_return(tenant_id, return_no);
CREATE INDEX IF NOT EXISTS idx_item_batch_tenant_expiry ON item_batch(tenant_id, expiry_date);
CREATE INDEX IF NOT EXISTS idx_customer_tenant ON customer(tenant_id);
CREATE INDEX IF NOT EXISTS idx_customer_tenant_name ON customer(tenant_id, name);
CREATE INDEX IF NOT EXISTS idx_vendor_tenant ON vendor(tenant_id);
CREATE INDEX IF NOT EXISTS idx_vendor_tenant_name ON vendor(tenant_id, name);
CREATE INDEX IF NOT EXISTS idx_app_user_tenant ON app_user(tenant_id);
CREATE INDEX IF NOT EXISTS idx_app_user_tenant_username ON app_user(tenant_id, username);
CREATE INDEX IF NOT EXISTS idx_audit_log_tenant ON audit_log(tenant_id);
CREATE INDEX IF NOT EXISTS idx_held_sale_tenant_held_at ON held_sale(tenant_id, held_at DESC);
CREATE INDEX IF NOT EXISTS idx_held_sale_item_sale ON held_sale_item(held_sale_id);
CREATE INDEX IF NOT EXISTS idx_held_sale_payment_sale ON held_sale_payment(held_sale_id, tenant_id, line_no);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_doctor ON sales_invoice(tenant_id, doctor_id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_customer ON sales_invoice(tenant_id, customer_id);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_vendor ON purchase_invoice(tenant_id, vendor_id);
CREATE INDEX IF NOT EXISTS idx_app_user_tenant_role ON app_user(tenant_id, role_id);
CREATE INDEX IF NOT EXISTS idx_financial_year_closure_tenant_date ON financial_year_closure(tenant_id, closure_date DESC);
CREATE INDEX IF NOT EXISTS idx_financial_year_closure_item_closure ON financial_year_closure_item(closure_id);
CREATE INDEX IF NOT EXISTS idx_financial_year_closure_item_tenant_item ON financial_year_closure_item(tenant_id, item_id);

-- ======================================================
-- 10. IDEMPOTENT MAINTENANCE (For existing databases)
-- ======================================================
-- These ensure that any missed columns from early prototypes are added safely.

DO $$ 
BEGIN 
    -- Align tenant-owned unique identifiers with tenant scope
    ALTER TABLE app_user DROP CONSTRAINT IF EXISTS app_user_username_key;
    ALTER TABLE customer DROP CONSTRAINT IF EXISTS customer_phone_key;
    ALTER TABLE item DROP CONSTRAINT IF EXISTS item_barcode_key;
    ALTER TABLE drug_schedule DROP CONSTRAINT IF EXISTS drug_schedule_name_key;
    ALTER TABLE unit DROP CONSTRAINT IF EXISTS unit_unit_code_key;
    ALTER TABLE brand DROP CONSTRAINT IF EXISTS brand_name_key;
    ALTER TABLE manufacturer DROP CONSTRAINT IF EXISTS manufacturer_name_key;
    ALTER TABLE category DROP CONSTRAINT IF EXISTS category_name_key;
    ALTER TABLE generic_content DROP CONSTRAINT IF EXISTS generic_content_name_key;
    ALTER TABLE sales_invoice DROP CONSTRAINT IF EXISTS sales_invoice_invoice_no_key;
    ALTER TABLE purchase_invoice DROP CONSTRAINT IF EXISTS purchase_invoice_invoice_no_key;
    ALTER TABLE sales_return DROP CONSTRAINT IF EXISTS sales_return_return_no_key;
    ALTER TABLE purchase_return DROP CONSTRAINT IF EXISTS purchase_return_return_no_key;
    CREATE UNIQUE INDEX IF NOT EXISTS uq_drug_schedule_tenant_name ON drug_schedule(tenant_id, name);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_unit_tenant_code ON unit(tenant_id, unit_code) WHERE unit_code IS NOT NULL AND unit_code <> '';
    CREATE UNIQUE INDEX IF NOT EXISTS uq_brand_tenant_name ON brand(tenant_id, name);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_manufacturer_tenant_name ON manufacturer(tenant_id, name);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_category_tenant_name ON category(tenant_id, name);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_generic_content_tenant_name ON generic_content(tenant_id, name);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_app_user_tenant_username ON app_user(tenant_id, username);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_tenant_phone ON customer(tenant_id, phone) WHERE phone IS NOT NULL AND phone <> '';
    CREATE UNIQUE INDEX IF NOT EXISTS uq_item_tenant_barcode ON item(tenant_id, barcode) WHERE barcode IS NOT NULL AND barcode <> '';
    CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_invoice_tenant_invoice_no ON sales_invoice(tenant_id, invoice_no);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_invoice_tenant_invoice_no ON purchase_invoice(tenant_id, invoice_no);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_return_tenant_return_no ON sales_return(tenant_id, return_no);
    CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_return_tenant_return_no ON purchase_return(tenant_id, return_no);

    -- Generic salt sync
    ALTER TABLE item ADD COLUMN IF NOT EXISTS drug_schedule_id INTEGER REFERENCES drug_schedule(id);

    -- Company Settings missing columns
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS mobile VARCHAR(20);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS address_line_2 TEXT;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS cin_no VARCHAR(50);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS footer_message TEXT;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS gst_no VARCHAR(50);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS drug_license_no VARCHAR(100);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS fssai_no VARCHAR(50);
    ALTER TABLE tax ADD COLUMN IF NOT EXISTS tax_type VARCHAR(20) DEFAULT 'TAXABLE';
    ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS gst_supply_category VARCHAR(20) DEFAULT 'TAXABLE';
    ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS gst_supply_category VARCHAR(20) DEFAULT 'TAXABLE';

    -- GST compliance master data fields
    ALTER TABLE customer ADD COLUMN IF NOT EXISTS legal_name VARCHAR(150);
    ALTER TABLE customer ADD COLUMN IF NOT EXISTS state_code VARCHAR(2);
    ALTER TABLE customer ADD COLUMN IF NOT EXISTS gst_registration_type VARCHAR(30) DEFAULT 'UNREGISTERED';
    ALTER TABLE vendor ADD COLUMN IF NOT EXISTS legal_name VARCHAR(150);
    ALTER TABLE vendor ADD COLUMN IF NOT EXISTS state_code VARCHAR(2);
    ALTER TABLE vendor ADD COLUMN IF NOT EXISTS gst_registration_type VARCHAR(30) DEFAULT 'UNREGISTERED';
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS document_type VARCHAR(30) DEFAULT 'INV';
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS supply_type VARCHAR(30) DEFAULT 'B2C';
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS place_of_supply_state_code VARCHAR(2);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS is_reverse_charge BOOLEAN DEFAULT FALSE;
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS filing_period VARCHAR(7);
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_invoice_no VARCHAR(50);
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS place_of_supply_state_code VARCHAR(2);
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS is_reverse_charge BOOLEAN DEFAULT FALSE;
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS filing_period VARCHAR(7);
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_filing_period') THEN
        CREATE TABLE gst_filing_period (
            id SERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL DEFAULT 1,
            financial_year VARCHAR(10),
            tax_period VARCHAR(7) NOT NULL,
            return_frequency VARCHAR(20) DEFAULT 'MONTHLY',
            gstr1_status VARCHAR(20) DEFAULT 'OPEN',
            gstr3b_status VARCHAR(20) DEFAULT 'OPEN',
            portal_2b_imported_at TIMESTAMP,
            ims_imported_at TIMESTAMP,
            snapshot_locked BOOLEAN DEFAULT FALSE,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_portal_import_batch') THEN
        CREATE TABLE gst_portal_import_batch (
            id SERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL DEFAULT 1,
            tax_period VARCHAR(7) NOT NULL,
            import_type VARCHAR(30) NOT NULL,
            source_filename VARCHAR(255),
            source_checksum VARCHAR(128),
            status VARCHAR(20) DEFAULT 'PROCESSING',
            total_rows INTEGER DEFAULT 0,
            imported_rows INTEGER DEFAULT 0,
            error_rows INTEGER DEFAULT 0,
            error_message TEXT,
            imported_by INTEGER REFERENCES app_user(id),
            started_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            completed_at TIMESTAMP
        );
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_portal_purchase_doc') THEN
        CREATE TABLE gst_portal_purchase_doc (
            id BIGSERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL DEFAULT 1,
            batch_id INTEGER REFERENCES gst_portal_import_batch(id) ON DELETE CASCADE,
            tax_period VARCHAR(7) NOT NULL,
            source_type VARCHAR(20) NOT NULL,
            portal_section VARCHAR(30),
            supplier_gstin VARCHAR(20),
            supplier_name VARCHAR(255),
            document_type VARCHAR(20),
            document_number VARCHAR(100),
            document_date DATE,
            pos_state_code VARCHAR(5),
            is_reverse_charge BOOLEAN DEFAULT FALSE,
            taxable_value DECIMAL(14,2) DEFAULT 0,
            cgst_amount DECIMAL(14,2) DEFAULT 0,
            sgst_amount DECIMAL(14,2) DEFAULT 0,
            igst_amount DECIMAL(14,2) DEFAULT 0,
            cess_amount DECIMAL(14,2) DEFAULT 0,
            total_tax DECIMAL(14,2) DEFAULT 0,
            total_value DECIMAL(14,2) DEFAULT 0,
            itc_availability VARCHAR(30),
            ims_action VARCHAR(20),
            raw_payload TEXT,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;
    ALTER TABLE gst_portal_purchase_doc ADD COLUMN IF NOT EXISTS ims_action VARCHAR(20);
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_reconciliation_result') THEN
        CREATE TABLE gst_reconciliation_result (
            id BIGSERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL DEFAULT 1,
            tax_period VARCHAR(7) NOT NULL,
            recon_type VARCHAR(20) NOT NULL,
            purchase_invoice_id INTEGER REFERENCES purchase_invoice(id),
            sales_invoice_id INTEGER REFERENCES sales_invoice(id),
            portal_purchase_doc_id BIGINT REFERENCES gst_portal_purchase_doc(id),
            match_key VARCHAR(255),
            status VARCHAR(30) NOT NULL,
            reason_code VARCHAR(50),
            taxable_diff DECIMAL(14,2) DEFAULT 0,
            tax_diff DECIMAL(14,2) DEFAULT 0,
            invoice_value_diff DECIMAL(14,2) DEFAULT 0,
            action_required VARCHAR(50),
            reviewed_by INTEGER REFERENCES app_user(id),
            reviewed_at TIMESTAMP,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_reconciliation_action') THEN
        CREATE TABLE gst_reconciliation_action (
            id BIGSERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL DEFAULT 1,
            reconciliation_result_id BIGINT REFERENCES gst_reconciliation_result(id) ON DELETE CASCADE,
            action_type VARCHAR(50) NOT NULL,
            action_note TEXT,
            action_by INTEGER REFERENCES app_user(id),
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;
	    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_filing_snapshot') THEN
	        CREATE TABLE gst_filing_snapshot (
	            id SERIAL PRIMARY KEY,
	            tenant_id INTEGER NOT NULL DEFAULT 1,
	            tax_period VARCHAR(7) NOT NULL,
	            snapshot_type VARCHAR(20) NOT NULL,
	            payload JSONB NOT NULL,
	            generated_by INTEGER REFERENCES app_user(id),
	            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
	        );
	    END IF;
	    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_filed_return') THEN
	        CREATE TABLE gst_filed_return (
	            id BIGSERIAL PRIMARY KEY,
	            tenant_id INTEGER NOT NULL DEFAULT 1,
	            tax_period VARCHAR(7) NOT NULL,
	            return_type VARCHAR(20) NOT NULL,
	            arn VARCHAR(64),
	            filed_at TIMESTAMP,
	            status VARCHAR(30),
	            payload JSONB NOT NULL,
	            imported_by INTEGER REFERENCES app_user(id),
	            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
	        );
	    END IF;
	    CREATE INDEX IF NOT EXISTS idx_gst_filed_return_tenant_period_type_created
	        ON gst_filed_return(tenant_id, tax_period, return_type, created_at DESC);
	    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_gstr1_manual_row') THEN
	        CREATE TABLE gst_gstr1_manual_row (
	            id BIGSERIAL PRIMARY KEY,
	            tenant_id INTEGER NOT NULL DEFAULT 1,
	            tax_period VARCHAR(7) NOT NULL,
	            section VARCHAR(30) NOT NULL,
	            payload JSONB NOT NULL,
	            imported_by INTEGER REFERENCES app_user(id),
	            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
	        );
	    END IF;
	    CREATE INDEX IF NOT EXISTS idx_gst_gstr1_manual_row_tenant_period_section_created
	        ON gst_gstr1_manual_row(tenant_id, tax_period, section, created_at DESC);
	    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='uq_gst_filing_period_tenant_period') THEN
	        ALTER TABLE gst_filing_period ADD CONSTRAINT uq_gst_filing_period_tenant_period UNIQUE (tenant_id, tax_period);
	    END IF;
    CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_filing_period ON sales_invoice(tenant_id, filing_period);
    CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_filing_period ON purchase_invoice(tenant_id, filing_period);

    -- Increase column lengths for medicine data
    ALTER TABLE brand ALTER COLUMN name TYPE VARCHAR(255);
    ALTER TABLE manufacturer ALTER COLUMN name TYPE VARCHAR(255);
    ALTER TABLE category ALTER COLUMN name TYPE VARCHAR(255);
    ALTER TABLE rack ALTER COLUMN name TYPE VARCHAR(255);
    ALTER TABLE item_group ALTER COLUMN name TYPE VARCHAR(255);
    ALTER TABLE generic_content ALTER COLUMN name TYPE VARCHAR(500);
    ALTER TABLE item ALTER COLUMN name TYPE VARCHAR(255);
    ALTER TABLE item ALTER COLUMN generic_name TYPE VARCHAR(500);
    -- Shortage missing columns
    ALTER TABLE shortage ADD COLUMN IF NOT EXISTS vendor_id INTEGER REFERENCES vendor(id);
    ALTER TABLE shortage ADD COLUMN IF NOT EXISTS fulfilled_qty INTEGER DEFAULT 0;
    ALTER TABLE shortage ADD COLUMN IF NOT EXISTS order_ref VARCHAR(50);
    ALTER TABLE shortage ADD COLUMN IF NOT EXISTS ordered_at TIMESTAMP;
    ALTER TABLE shortage ADD COLUMN IF NOT EXISTS fulfilled_at TIMESTAMP;
    ALTER TABLE shortage ADD COLUMN IF NOT EXISTS fulfilled_purchase_invoice_id INTEGER REFERENCES purchase_invoice(id);
    CREATE INDEX IF NOT EXISTS idx_shortage_tenant_order_ref ON shortage(tenant_id, order_ref);
    CREATE INDEX IF NOT EXISTS idx_shortage_procurement_tenant_status_ordered
        ON shortage(tenant_id, status, COALESCE(ordered_at, created_at) DESC, id DESC);

    -- Vendor Payment missing columns
    ALTER TABLE vendor_payment ADD COLUMN IF NOT EXISTS purchase_invoice_id INTEGER REFERENCES purchase_invoice(id);

    -- Controlled drug compliance registers
    ALTER TABLE narcotics_register ADD COLUMN IF NOT EXISTS doctor_address TEXT;
    ALTER TABLE narcotics_register ADD COLUMN IF NOT EXISTS record_status VARCHAR(20) DEFAULT 'Active';
    ALTER TABLE narcotics_register ADD COLUMN IF NOT EXISTS voided_at TIMESTAMP;
    ALTER TABLE narcotics_register ADD COLUMN IF NOT EXISTS void_reason TEXT;

    -- Day Closure missing status and opened_at
    ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'Closed';
    ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS opened_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='h1_dispensing_register') THEN
        CREATE TABLE h1_dispensing_register (
            id SERIAL PRIMARY KEY,
            sale_invoice_id INTEGER REFERENCES sales_invoice(id),
            item_id INTEGER REFERENCES item(id),
            item_name VARCHAR(200) NOT NULL,
            batch_no VARCHAR(100),
            quantity INTEGER NOT NULL,
            customer_id INTEGER REFERENCES customer(id),
            customer_name VARCHAR(150),
            customer_phone VARCHAR(20),
            customer_address TEXT,
            doctor_name VARCHAR(150),
            doctor_registration_no VARCHAR(50),
            doctor_address TEXT,
            dispensed_by INTEGER REFERENCES app_user(id),
            dispensed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            notes TEXT,
            record_status VARCHAR(20) DEFAULT 'Active',
            voided_at TIMESTAMP,
            void_reason TEXT,
            tenant_id INTEGER DEFAULT 1
        );
    END IF;
    INSERT INTO h1_dispensing_register (
        sale_invoice_id, item_id, item_name, batch_no, quantity, customer_id, customer_name, customer_phone,
        customer_address, doctor_name, doctor_registration_no, doctor_address, dispensed_by, dispensed_at, notes, tenant_id
    )
    SELECT
        si.id,
        sit.item_id,
        i.name,
        sit.batch_no,
        sit.quantity,
        c.id,
        c.name,
        c.phone,
        c.address,
        si.doctor_name,
        d.registration_no,
        d.address,
        si.created_by,
        si.invoice_date,
        'Backfilled from historical H1 sales',
        si.tenant_id
    FROM sales_item sit
    JOIN sales_invoice si ON sit.sales_id = si.id AND sit.tenant_id = si.tenant_id
    JOIN item i ON sit.item_id = i.id AND i.tenant_id = si.tenant_id
    JOIN drug_schedule ds ON i.drug_schedule_id = ds.id AND ds.tenant_id = si.tenant_id
    LEFT JOIN customer c ON si.customer_id = c.id AND c.tenant_id = si.tenant_id
    LEFT JOIN doctor d ON LOWER(d.name) = LOWER(si.doctor_name) AND d.tenant_id = si.tenant_id
    WHERE ds.name = 'H1'
      AND COALESCE(si.status, 'Active') <> 'Cancelled'
      AND NOT EXISTS (
          SELECT 1
          FROM h1_dispensing_register h1
          WHERE h1.sale_invoice_id = si.id
            AND h1.item_id = sit.item_id
            AND COALESCE(h1.batch_no, '') = COALESCE(sit.batch_no, '')
            AND h1.tenant_id = si.tenant_id
      );
    CREATE INDEX IF NOT EXISTS idx_narcotics_tenant_date_status ON narcotics_register(tenant_id, dispensed_at DESC, record_status);
    CREATE INDEX IF NOT EXISTS idx_h1_register_tenant_date_status ON h1_dispensing_register(tenant_id, dispensed_at DESC, record_status);
    CREATE INDEX IF NOT EXISTS idx_h1_register_tenant_invoice ON h1_dispensing_register(tenant_id, sale_invoice_id);
    CREATE INDEX IF NOT EXISTS idx_doctor_tenant_name_lower ON doctor(tenant_id, LOWER(name));

    -- High-Performance Analytics Cache
    CREATE TABLE IF NOT EXISTS item_analytics (
        item_id INTEGER PRIMARY KEY REFERENCES item(id),
        tenant_id INTEGER NOT NULL,
        average_daily_sales NUMERIC(10,4) DEFAULT 0,
        days_of_cover NUMERIC(10,2) DEFAULT 999,
        inventory_risk VARCHAR(50) DEFAULT 'Low',
        suggested_reorder NUMERIC(12,2) DEFAULT 0,
        last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP
    );
    CREATE INDEX IF NOT EXISTS idx_item_analytics_tenant ON item_analytics(tenant_id);
    CREATE INDEX IF NOT EXISTS idx_item_analytics_risk ON item_analytics(tenant_id, inventory_risk);

    -- Customer payment ledger
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='customer_payment') THEN
        CREATE TABLE customer_payment (
            id SERIAL PRIMARY KEY,
            receipt_no VARCHAR(50),
            customer_id INTEGER REFERENCES customer(id),
            sales_invoice_id INTEGER REFERENCES sales_invoice(id),
            payment_date DATE NOT NULL,
            amount DECIMAL(12,2) NOT NULL,
            payment_mode VARCHAR(50) NOT NULL,
            notes TEXT,
            tenant_id INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;
    ALTER TABLE customer_payment ADD COLUMN IF NOT EXISTS receipt_no VARCHAR(50);
    ALTER TABLE customer_payment ADD COLUMN IF NOT EXISTS sales_invoice_id INTEGER REFERENCES sales_invoice(id);

    -- Purchase return / debit note tracking fields
    ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS document_type VARCHAR(30) NOT NULL DEFAULT 'Purchase Return';
    ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS issue_type VARCHAR(50);
    ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS claim_status VARCHAR(30) DEFAULT 'Processed';
    ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS inventory_updated BOOLEAN DEFAULT TRUE;
    ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS financial_impact_applied BOOLEAN DEFAULT FALSE;
    UPDATE purchase_return
    SET document_type = 'Debit Note',
        issue_type = COALESCE(NULLIF(issue_type, ''), 'Supplier Claim'),
        claim_status = CASE
            WHEN claim_status IS NULL OR claim_status = '' OR claim_status = 'Processed' THEN 'Open'
            ELSE claim_status
        END,
        inventory_updated = FALSE
    WHERE return_no LIKE 'DN-%';
    UPDATE purchase_invoice pi
    SET balance_amount = GREATEST(COALESCE(pi.balance_amount, 0) - adj.total_adjustment, 0),
        payment_status = CASE
            WHEN GREATEST(COALESCE(pi.balance_amount, 0) - adj.total_adjustment, 0) <= 0 THEN 'Paid'
            WHEN COALESCE(pi.paid_amount, 0) > 0 THEN 'Partial'
            ELSE 'Pending'
        END
    FROM (
        SELECT purchase_id, tenant_id, COALESCE(SUM(net_amount), 0) AS total_adjustment
        FROM purchase_return
        WHERE purchase_id IS NOT NULL
          AND COALESCE(financial_impact_applied, FALSE) = FALSE
          AND (
              document_type = 'Purchase Return'
              OR inventory_updated = TRUE
              OR (document_type = 'Debit Note' AND LOWER(COALESCE(claim_status, '')) IN ('settled', 'closed'))
          )
        GROUP BY purchase_id, tenant_id
    ) adj
    WHERE pi.id = adj.purchase_id
      AND pi.tenant_id = adj.tenant_id;
    UPDATE purchase_return
    SET financial_impact_applied = TRUE
    WHERE COALESCE(financial_impact_applied, FALSE) = FALSE
      AND (
          document_type = 'Purchase Return'
          OR inventory_updated = TRUE
          OR (document_type = 'Debit Note' AND LOWER(COALESCE(claim_status, '')) IN ('settled', 'closed'))
      );
    UPDATE vendor v
    SET outstanding_balance = COALESCE(adj.total_outstanding, 0)
    FROM (
        SELECT vendor_id, tenant_id, COALESCE(SUM(balance_amount), 0) AS total_outstanding
        FROM purchase_invoice
        WHERE balance_amount > 0
        GROUP BY vendor_id, tenant_id
    ) adj
    WHERE v.id = adj.vendor_id
      AND v.tenant_id = adj.tenant_id;
    UPDATE vendor
    SET outstanding_balance = 0
    WHERE NOT EXISTS (
        SELECT 1 FROM purchase_invoice pi
        WHERE pi.vendor_id = vendor.id
          AND pi.tenant_id = vendor.tenant_id
          AND pi.balance_amount > 0
    );
    CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_type_status_date ON purchase_return(tenant_id, document_type, claim_status, return_date DESC);

    -- Sales invoice payment integration fields
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transaction_id VARCHAR(100);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS terminal_id VARCHAR(100);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS payment_response TEXT;
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS paid_amount DECIMAL(12,2) DEFAULT 0;
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS reissued_credit_note_no VARCHAR(100);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS reissued_credit_amount DECIMAL(12,2) DEFAULT 0;
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS balance_amount DECIMAL(12,2) DEFAULT 0;
    CREATE INDEX IF NOT EXISTS idx_sales_invoice_pending_customer ON sales_invoice(tenant_id, customer_id, invoice_date)
        WHERE balance_amount > 0 AND status <> 'Cancelled';

    -- Purchase invoice settlement fields
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS paid_amount DECIMAL(12,2) DEFAULT 0;
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS balance_amount DECIMAL(12,2) DEFAULT 0;
    CREATE INDEX IF NOT EXISTS idx_purchase_invoice_pending_vendor ON purchase_invoice(tenant_id, vendor_id, invoice_date) WHERE balance_amount > 0;
    CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_purchase ON purchase_return(tenant_id, purchase_id);
    CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_date ON purchase_return(tenant_id, return_date DESC);

    -- Purchase item tax and discount breakdown
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS unit_ratio DECIMAL(10,2) DEFAULT 1;
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS discount_percent DECIMAL(5,2) DEFAULT 0;
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS discount_amount DECIMAL(10,2) DEFAULT 0;
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS cgst_amount DECIMAL(10,2) DEFAULT 0;
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS sgst_amount DECIMAL(10,2) DEFAULT 0;

    -- Vendor-aware batch tracking
    ALTER TABLE item_batch ADD COLUMN IF NOT EXISTS vendor_id INTEGER REFERENCES vendor(id);
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS batch_id INTEGER REFERENCES item_batch(id);
    ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS batch_id INTEGER REFERENCES item_batch(id);
    ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS batch_id INTEGER REFERENCES item_batch(id);
    ALTER TABLE purchase_return_item ADD COLUMN IF NOT EXISTS batch_id INTEGER REFERENCES item_batch(id);
    ALTER TABLE held_sale_item ADD COLUMN IF NOT EXISTS batch_id INTEGER REFERENCES item_batch(id);
    ALTER TABLE inventory_ledger ADD COLUMN IF NOT EXISTS batch_id INTEGER REFERENCES item_batch(id);

    UPDATE item_batch ib
    SET vendor_id = vendor_scope.vendor_id
    FROM (
        SELECT pi.item_id,
               pi.batch_no,
               pi.tenant_id,
               MIN(p.vendor_id) AS vendor_id
        FROM purchase_item pi
        JOIN purchase_invoice p ON p.id = pi.purchase_id AND p.tenant_id = pi.tenant_id
        WHERE p.vendor_id IS NOT NULL
        GROUP BY pi.item_id, pi.batch_no, pi.tenant_id
        HAVING COUNT(DISTINCT p.vendor_id) = 1
    ) vendor_scope
    WHERE ib.vendor_id IS NULL
      AND ib.item_id = vendor_scope.item_id
      AND ib.batch_no = vendor_scope.batch_no
      AND ib.tenant_id = vendor_scope.tenant_id;

    UPDATE purchase_item pi
    SET batch_id = ib.id
    FROM purchase_invoice p,
         item_batch ib
    WHERE pi.batch_id IS NULL
      AND p.id = pi.purchase_id
      AND p.tenant_id = pi.tenant_id
      AND ib.item_id = pi.item_id
      AND ib.batch_no = pi.batch_no
      AND ib.tenant_id = pi.tenant_id
      AND (
          (ib.vendor_id IS NULL AND p.vendor_id IS NULL)
          OR ib.vendor_id = p.vendor_id
      );

    UPDATE sales_item si
    SET batch_id = ib.id
    FROM item_batch ib
    WHERE si.batch_id IS NULL
      AND ib.item_id = si.item_id
      AND ib.batch_no = si.batch_no
      AND ib.tenant_id = si.tenant_id;

    UPDATE held_sale_item hsi
    SET batch_id = ib.id
    FROM item_batch ib
    WHERE hsi.batch_id IS NULL
      AND ib.item_id = hsi.item_id
      AND ib.batch_no = hsi.batch_no
      AND ib.tenant_id = hsi.tenant_id;

    UPDATE sales_return_item sri
    SET batch_id = si.batch_id
    FROM sales_item si
    WHERE sri.batch_id IS NULL
      AND sri.sales_item_id = si.id
      AND sri.tenant_id = si.tenant_id;

    UPDATE purchase_return_item pri
    SET batch_id = pi.batch_id
    FROM purchase_item pi
    WHERE pri.batch_id IS NULL
      AND pri.purchase_item_id = pi.id
      AND pri.tenant_id = pi.tenant_id;

    UPDATE inventory_ledger l
    SET batch_id = ib.id
    FROM item_batch ib
    WHERE l.batch_id IS NULL
      AND ib.item_id = l.item_id
      AND COALESCE(ib.batch_no, '') = COALESCE(l.batch_no, '')
      AND ib.tenant_id = l.tenant_id;

    -- Item unit ratio hardening
    UPDATE item SET ratio = 1.00 WHERE ratio IS NULL OR ratio <= 0;
    ALTER TABLE item ALTER COLUMN ratio SET DEFAULT 1.00;
    ALTER TABLE item ALTER COLUMN ratio SET NOT NULL;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='item_ratio_positive') THEN
        ALTER TABLE item ADD CONSTRAINT item_ratio_positive CHECK (ratio > 0);
    END IF;

    -- Inventory non-negative stock hardening (prevents negative stock corruption)
    -- For existing databases, first normalize any legacy negative values to 0 so constraints can be applied safely.
    UPDATE item SET current_stock = GREATEST(COALESCE(current_stock, 0), 0) WHERE current_stock IS NULL OR current_stock < 0;
    UPDATE item_batch SET quantity = GREATEST(COALESCE(quantity, 0), 0) WHERE quantity IS NULL OR quantity < 0;
    ALTER TABLE item ALTER COLUMN current_stock SET DEFAULT 0;
    ALTER TABLE item ALTER COLUMN current_stock SET NOT NULL;
    ALTER TABLE item_batch ALTER COLUMN quantity SET DEFAULT 0;
    ALTER TABLE item_batch ALTER COLUMN quantity SET NOT NULL;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='item_current_stock_nonnegative') THEN
        ALTER TABLE item ADD CONSTRAINT item_current_stock_nonnegative CHECK (current_stock >= 0);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='item_batch_quantity_nonnegative') THEN
        ALTER TABLE item_batch ADD CONSTRAINT item_batch_quantity_nonnegative CHECK (quantity >= 0);
    END IF;

    -- Company settings loyalty configuration
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS loyalty_enabled BOOLEAN DEFAULT true;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS loyalty_points_per_100 INTEGER DEFAULT 1;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS loyalty_min_redeem_points INTEGER DEFAULT 100;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS loyalty_value_per_point DECIMAL(10,2) DEFAULT 1.00;

    -- PED (Payment Electronic Device) configuration
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS ped_enabled BOOLEAN DEFAULT false;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS ped_provider VARCHAR(100);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS ped_connection_mode VARCHAR(50);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS ped_ip_address VARCHAR(50);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS ped_config TEXT;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS phonepe_merchant_id VARCHAR(100);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS phonepe_terminal_id VARCHAR(100);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS phonepe_salt_key VARCHAR(255);
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS phonepe_salt_index INTEGER DEFAULT 0;
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS e_invoice_enabled BOOLEAN DEFAULT false;

    -- Vendor-aware batch uniqueness
    ALTER TABLE item_batch DROP CONSTRAINT IF EXISTS item_batch_item_id_batch_no_tenant_id_key;
    CREATE UNIQUE INDEX IF NOT EXISTS uq_item_batch_tenant_item_batch_vendor
        ON item_batch (tenant_id, item_id, batch_no, vendor_id)
        WHERE vendor_id IS NOT NULL;
    CREATE UNIQUE INDEX IF NOT EXISTS uq_item_batch_tenant_item_batch_legacy
        ON item_batch (tenant_id, item_id, batch_no)
        WHERE vendor_id IS NULL;

    -- Speed up Dashboard and Analytics queries
    CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date ON sales_invoice (tenant_id, invoice_date);
    CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date ON purchase_invoice (tenant_id, invoice_date);
    CREATE INDEX IF NOT EXISTS idx_gst_filing_period_tenant_period ON gst_filing_period (tenant_id, tax_period);
    CREATE INDEX IF NOT EXISTS idx_gst_portal_import_batch_tenant_period ON gst_portal_import_batch (tenant_id, tax_period, import_type, started_at DESC);
    CREATE INDEX IF NOT EXISTS idx_gst_portal_purchase_doc_tenant_period ON gst_portal_purchase_doc (tenant_id, tax_period, source_type);
    CREATE INDEX IF NOT EXISTS idx_gst_portal_purchase_doc_match_key ON gst_portal_purchase_doc (tenant_id, tax_period, supplier_gstin, document_number);
    CREATE INDEX IF NOT EXISTS idx_gst_reconciliation_result_tenant_period_type ON gst_reconciliation_result (tenant_id, tax_period, recon_type);
    CREATE INDEX IF NOT EXISTS idx_gst_reconciliation_action_tenant_result ON gst_reconciliation_action (tenant_id, reconciliation_result_id, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_gst_filing_snapshot_tenant_period_type ON gst_filing_snapshot (tenant_id, tax_period, snapshot_type, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_date ON sales_return (tenant_id, return_date);
    CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_sales ON sales_return (tenant_id, sales_id);
    CREATE INDEX IF NOT EXISTS idx_sales_invoice_invoice_no_trgm ON sales_invoice USING gin (lower(invoice_no) gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_purchase_invoice_invoice_no_trgm ON purchase_invoice USING gin (lower(invoice_no) gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_sales_return_return_no_trgm ON sales_return USING gin (lower(return_no) gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_purchase_return_return_no_trgm ON purchase_return USING gin (lower(return_no) gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_item_batch_tenant_expiry ON item_batch (tenant_id, expiry_date);
    CREATE INDEX IF NOT EXISTS idx_item_batch_tenant_vendor_item_expiry ON item_batch (tenant_id, vendor_id, item_id, expiry_date);
    CREATE INDEX IF NOT EXISTS idx_item_batch_positive_tenant_item_expiry ON item_batch (tenant_id, item_id, expiry_date)
        WHERE quantity > 0;
    CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_sales ON sales_item (tenant_id, sales_id);
    CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_batch ON sales_item (tenant_id, batch_id);
    CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_item ON sales_item (tenant_id, item_id);
    CREATE INDEX IF NOT EXISTS idx_purchase_item_tenant_batch ON purchase_item (tenant_id, batch_id);
    CREATE INDEX IF NOT EXISTS idx_sales_return_item_tenant_batch ON sales_return_item (tenant_id, batch_id);
    CREATE INDEX IF NOT EXISTS idx_purchase_return_item_tenant_batch ON purchase_return_item (tenant_id, batch_id);
    CREATE INDEX IF NOT EXISTS idx_inventory_ledger_tenant_batch ON inventory_ledger (tenant_id, batch_id, created_at);
    CREATE INDEX IF NOT EXISTS idx_item_tenant_active ON item (tenant_id, is_active);
    CREATE INDEX IF NOT EXISTS idx_item_intelligence_cold_order
        ON item (
            tenant_id,
            (CASE
                WHEN COALESCE(current_stock, 0) <= 0 THEN 0
                WHEN COALESCE(current_stock, 0) <= COALESCE(reorder_level, 0)
                    AND COALESCE(reorder_level, 0) > 0 THEN 2
                ELSE 4
            END),
            name
        )
        INCLUDE (id, current_stock, reorder_level)
        WHERE is_active = true;
    -- Advanced Search Optimization (Trigram indexing for wildcard search)
    IF NOT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_trgm') THEN
        CREATE EXTENSION IF NOT EXISTS pg_trgm;
    END IF;
    CREATE INDEX IF NOT EXISTS idx_item_name_trgm ON item USING gin (name gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_item_generic_trgm ON item USING gin (generic_name gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_item_barcode_trgm ON item USING gin (barcode gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_item_batch_batch_no_trgm ON item_batch USING gin (batch_no gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_item_barcode_tenant ON item (barcode, tenant_id);
    CREATE INDEX IF NOT EXISTS idx_brand_name_trgm ON brand USING gin (name gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_manufacturer_name_trgm ON manufacturer USING gin (name gin_trgm_ops);

    -- Customer Search Optimization
    CREATE INDEX IF NOT EXISTS idx_customer_name_trgm ON customer USING gin (name gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_customer_phone_trgm ON customer USING gin (phone gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_customer_email_trgm ON customer USING gin (email gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_vendor_name_trgm ON vendor USING gin (name gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_vendor_contact_person_trgm ON vendor USING gin (contact_person gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_vendor_phone_trgm ON vendor USING gin (phone gin_trgm_ops);
    CREATE INDEX IF NOT EXISTS idx_vendor_email_trgm ON vendor USING gin (email gin_trgm_ops);

    -- ======================================================
    -- ADVANCE ORDERS MODULE
    -- ======================================================
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='advance_order') THEN
        CREATE TABLE advance_order (
            id SERIAL PRIMARY KEY,
            order_no VARCHAR(50) NOT NULL,
            customer_id INTEGER REFERENCES customer(id),
            customer_name VARCHAR(255) NOT NULL,
            customer_phone VARCHAR(30),
            doctor_name VARCHAR(150),
            prescription_no VARCHAR(100),
            required_by_date DATE,
            notes TEXT,
            status VARCHAR(40) DEFAULT 'PENDING',
            -- Status values: PENDING | STOCK_AVAILABLE | PROCUREMENT_NEEDED
            -- AWAITING_PROCUREMENT | PARTIALLY_READY | READY_FOR_PICKUP
            -- CONVERTED | PARTIALLY_CONVERTED | CANCELLED | EXPIRED
            advance_amount_paid DECIMAL(12,2) DEFAULT 0,
            payment_mode VARCHAR(50),
            converted_sale_id INTEGER REFERENCES sales_invoice(id),
            created_by INTEGER REFERENCES app_user(id),
            tenant_id INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
        CREATE UNIQUE INDEX uq_advance_order_tenant_order_no ON advance_order(tenant_id, order_no);
    END IF;

    ALTER TABLE advance_order ADD COLUMN IF NOT EXISTS estimated_total_amount DECIMAL(12,2) DEFAULT 0;

    ALTER TABLE advance_order ADD COLUMN IF NOT EXISTS refund_date TIMESTAMP;

    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='advance_order_item') THEN
        CREATE TABLE advance_order_item (
            id SERIAL PRIMARY KEY,
            advance_order_id INTEGER REFERENCES advance_order(id) ON DELETE CASCADE,
            item_id INTEGER REFERENCES item(id),
            item_name VARCHAR(255) NOT NULL,
            generic_name VARCHAR(500),
            quantity INTEGER NOT NULL DEFAULT 1,
            reserved_quantity INTEGER DEFAULT 0,
            procured_quantity INTEGER DEFAULT 0,
            unit_mrp DECIMAL(10,2) DEFAULT 0,
            item_status VARCHAR(40) DEFAULT 'PENDING',
            -- Item Status: PENDING | IN_STOCK | RESERVED | PROCUREMENT_NEEDED
            -- AWAITING_PROCUREMENT | PROCURED | CONVERTED | CANCELLED
            shortage_id INTEGER REFERENCES shortage(id),
            notes TEXT,
            tenant_id INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='advance_order_item_receipt') THEN
        CREATE TABLE advance_order_item_receipt (
            id BIGSERIAL PRIMARY KEY,
            advance_order_id INTEGER REFERENCES advance_order(id) ON DELETE CASCADE,
            advance_order_item_id INTEGER REFERENCES advance_order_item(id) ON DELETE CASCADE,
            shortage_id INTEGER REFERENCES shortage(id),
            purchase_invoice_id INTEGER REFERENCES purchase_invoice(id),
            batch_id INTEGER REFERENCES item_batch(id),
            batch_no VARCHAR(100),
            expiry_date DATE,
            quantity_received INTEGER NOT NULL DEFAULT 0,
            vendor_id INTEGER REFERENCES vendor(id),
            tenant_id INTEGER DEFAULT 1,
            received_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='advance_order_activity_log') THEN
        CREATE TABLE advance_order_activity_log (
            id BIGSERIAL PRIMARY KEY,
            advance_order_id INTEGER REFERENCES advance_order(id) ON DELETE CASCADE,
            action VARCHAR(50) NOT NULL,
            description TEXT,
            performed_by INTEGER REFERENCES app_user(id),
            tenant_id INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;

    -- Indexes for Advance Orders
    CREATE INDEX IF NOT EXISTS idx_advance_order_tenant_status ON advance_order(tenant_id, status);
    CREATE INDEX IF NOT EXISTS idx_advance_order_tenant_customer ON advance_order(tenant_id, customer_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_tenant_created ON advance_order(tenant_id, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_advance_order_item_order ON advance_order_item(advance_order_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_item_tenant_item ON advance_order_item(tenant_id, item_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_receipt_order ON advance_order_item_receipt(advance_order_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_receipt_item ON advance_order_item_receipt(advance_order_item_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_receipt_invoice ON advance_order_item_receipt(purchase_invoice_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_receipt_tenant_received ON advance_order_item_receipt(tenant_id, received_at DESC);
    CREATE INDEX IF NOT EXISTS idx_advance_order_log_order ON advance_order_activity_log(advance_order_id);
    CREATE INDEX IF NOT EXISTS idx_advance_order_log_tenant ON advance_order_activity_log(tenant_id, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_advance_order_name_trgm ON advance_order USING gin (customer_name gin_trgm_ops);

    -- ======================================================
    -- Tillio Multi-Vertical Migrations
    -- ======================================================

    -- Business Profile table
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='business_profile') THEN
        CREATE TABLE business_profile (
            id SERIAL PRIMARY KEY,
            vertical VARCHAR(30) NOT NULL DEFAULT 'PHARMACY',
            business_name VARCHAR(200) NOT NULL DEFAULT 'Tillio Store',
            tagline VARCHAR(200),
            icon_emoji VARCHAR(10) DEFAULT '🏪',
            tenant_id INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;

    -- Company Settings: business_vertical column
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS business_vertical VARCHAR(30) DEFAULT 'PHARMACY';

    -- Item: optional retail fields for clothing/fashion
    ALTER TABLE item ADD COLUMN IF NOT EXISTS color VARCHAR(50);
    ALTER TABLE item ADD COLUMN IF NOT EXISTS size VARCHAR(50);
    ALTER TABLE item ADD COLUMN IF NOT EXISTS style_code VARCHAR(50);
    ALTER TABLE item ADD COLUMN IF NOT EXISTS material VARCHAR(100);

    -- Item Batch: make expiry_date nullable for non-perishable verticals
    ALTER TABLE item_batch ALTER COLUMN expiry_date DROP NOT NULL;

    -- Item Variant table (for clothing size/color matrix)
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='item_variant') THEN
        CREATE TABLE item_variant (
            id SERIAL PRIMARY KEY,
            item_id INTEGER REFERENCES item(id) ON DELETE CASCADE,
            sku VARCHAR(100),
            color VARCHAR(50),
            size VARCHAR(50),
            variant_label VARCHAR(100),
            barcode VARCHAR(100),
            mrp DECIMAL(10,2),
            selling_rate DECIMAL(10,2),
            purchase_rate DECIMAL(10,2),
            current_stock INTEGER DEFAULT 0 CHECK (current_stock >= 0),
            is_active BOOLEAN DEFAULT true,
            tenant_id INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        );
    END IF;
    CREATE INDEX IF NOT EXISTS idx_item_variant_tenant_item ON item_variant(tenant_id, item_id);
    CREATE INDEX IF NOT EXISTS idx_item_variant_barcode ON item_variant(tenant_id, barcode) WHERE barcode IS NOT NULL AND barcode <> '';


    -- ====================================================================
    -- GST COMPLIANCE PHASE: IGST + Audit Trail + ITC + E-Invoice + E-Way Bill
    -- ====================================================================

    -- IGST columns on all transaction tables
    ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
    ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS is_interstate BOOLEAN DEFAULT FALSE;
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS is_interstate BOOLEAN DEFAULT FALSE;
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

    ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
    ALTER TABLE sales_return ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

    ALTER TABLE purchase_return_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
    ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

    CREATE INDEX IF NOT EXISTS idx_sales_item_interstate ON sales_item(is_interstate) WHERE is_interstate = TRUE;
    CREATE INDEX IF NOT EXISTS idx_purchase_item_interstate ON purchase_item(is_interstate) WHERE is_interstate = TRUE;

    -- GST Audit Trail
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_audit_trail') THEN
        CREATE TABLE gst_audit_trail (
            id BIGSERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL DEFAULT 1,
            tax_period VARCHAR(10),
            change_type VARCHAR(50) NOT NULL,
            affected_entity_type VARCHAR(50),
            affected_entity_id INTEGER,
            old_value JSONB,
            new_value JSONB,
            quantity_affected INTEGER,
            notification_status VARCHAR(30) DEFAULT 'UNREVIEWED',
            change_reason TEXT,
            changed_by INTEGER,
            changed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            reviewed_by INTEGER,
            reviewed_at TIMESTAMP
        );
    END IF;
    CREATE INDEX IF NOT EXISTS idx_gst_audit_tenant_period ON gst_audit_trail(tenant_id, tax_period);

    -- ITC Eligibility tracking
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_eligibility VARCHAR(30) DEFAULT 'ELIGIBLE';
    ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS itc_blocked_reason VARCHAR(100);

    -- E-Invoice stubs
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_irn VARCHAR(100);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_qr_data TEXT;
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_status VARCHAR(30) DEFAULT 'PENDING';
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_generated_at TIMESTAMP;
    ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_einvoice_irn VARCHAR(100);

    -- E-Way Bill stubs
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS eway_bill_no VARCHAR(20);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS vehicle_no VARCHAR(20);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transporter_name VARCHAR(100);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transporter_gstin VARCHAR(20);

    -- Composition scheme
    ALTER TABLE vendor ADD COLUMN IF NOT EXISTS composition_rate DECIMAL(5,2);
    ALTER TABLE customer ADD COLUMN IF NOT EXISTS is_composition_vendor BOOLEAN DEFAULT FALSE;

    -- Date-effective tax rates
    ALTER TABLE tax ADD COLUMN IF NOT EXISTS effective_from DATE;
    ALTER TABLE tax ADD COLUMN IF NOT EXISTS effective_to DATE;

    -- Invoice compliance fields
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS recipient_email VARCHAR(100);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS recipient_mobile VARCHAR(20);
    ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS supply_date_time TIMESTAMP;

    -- Return compliance
    ALTER TABLE sales_return ADD COLUMN IF NOT EXISTS return_reason VARCHAR(50);
    ALTER TABLE sales_return ADD COLUMN IF NOT EXISTS return_type VARCHAR(30) DEFAULT 'FULL';

    -- P2-2: Audit log hash chain for tamper detection
    ALTER TABLE audit_log ADD COLUMN IF NOT EXISTS previous_hash VARCHAR(64);
    ALTER TABLE audit_log ADD COLUMN IF NOT EXISTS current_hash VARCHAR(64);

    -- P3-3: Inventory Valuation Toggle
    ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS valuation_method VARCHAR(20) DEFAULT 'WEIGHTED_AVERAGE';

END $$;

-- P3-1: GSTR-1 Materialized Cache for Performance
CREATE UNLOGGED TABLE IF NOT EXISTS gstr1_materialized_cache (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    section VARCHAR(50),
    invoice_no VARCHAR(100),
    invoice_date DATE,
    gstin VARCHAR(20),
    recipient_name VARCHAR(255),
    pos_state_code VARCHAR(10),
    supply_nature VARCHAR(20),
    rate NUMERIC(10,2),
    taxable_value NUMERIC(15,2),
    total_cgst NUMERIC(15,2),
    total_sgst NUMERIC(15,2),
    total_igst NUMERIC(15,2),
    total_tax NUMERIC(15,2),
    total_value NUMERIC(15,2),
    total_invoice_value NUMERIC(15,2),
    reverse_charge BOOLEAN,
    invoice_type VARCHAR(50),
    document_type VARCHAR(50),
    original_invoice_no VARCHAR(100),
    original_invoice_date DATE,
    document_count INT,
    cess_amount NUMERIC(15,2),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_gstr1_cache_lookup ON gstr1_materialized_cache(tenant_id, period_start, period_end);

