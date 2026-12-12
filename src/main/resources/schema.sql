-- CredaERP Multi-Vertical Retail POS Schema (PostgreSQL)
-- Idempotent script for automated environment setup
-- Supports: Pharmacy, Clothing, Grocery, Electronics, Hardware, General Retail

-- ======================================================
-- 1. EXTENSIONS & FUNCTIONS
-- ======================================================
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ======================================================
-- 1.5 INTEGRITY TRIGGERS
-- ======================================================
--
-- PostgreSQL database dump
--

\restrict MSLfWn7OINKR7wg2TmXNe2JP9lpeC7U4PzRMnvdEYGLYUsCaoRAkhVMa3RCl1Nj

-- Dumped from database version 18.2 (Postgres.app)
-- Dumped by pg_dump version 18.2 (Postgres.app)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: pg_trgm; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;


--
-- Name: pgcrypto; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;


--
-- Name: fn_audit_log_hash_chain(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_audit_log_hash_chain() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    prev_hash VARCHAR(64);
    payload TEXT;
BEGIN
    -- Get the hash of the immediately preceding audit log for this tenant
    SELECT current_hash INTO prev_hash
      FROM audit_log
     WHERE tenant_id = NEW.tenant_id
     ORDER BY id DESC LIMIT 1;
     
    NEW.previous_hash := COALESCE(prev_hash, encode(digest('GENESIS', 'sha256'), 'hex'));
    
    -- Construct payload for current hash (ID is not yet generated, so we hash the immutable data)
    payload := CONCAT(NEW.tenant_id, '|', NEW.user_id, '|', NEW.action, '|', NEW.table_name, '|', NEW.record_id, '|', NEW.previous_hash);
    
    NEW.current_hash := encode(digest(payload, 'sha256'), 'hex');
    
    RETURN NEW;
END;
$$;


--
-- Name: fn_validate_purchase_return_total(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_validate_purchase_return_total() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    sum_items    NUMERIC(18,2);
    v_return_id  INT;
    t_id         INT;
    return_net   NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        v_return_id := OLD.return_id;
        t_id        := OLD.tenant_id;
    ELSE
        v_return_id := NEW.return_id;
        t_id        := NEW.tenant_id;
    END IF;

    SELECT net_amount INTO return_net
      FROM purchase_return
     WHERE id = v_return_id AND tenant_id = t_id;

    IF return_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items
      FROM purchase_return_item
     WHERE return_id = v_return_id AND tenant_id = t_id;

    IF ABS(sum_items - return_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Purchase return % total mismatch. '
            'Items sum (%) vs Return net (%)',
            v_return_id, sum_items, return_net;
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_validate_purchase_total(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_validate_purchase_total() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_sum_items      NUMERIC(18,2);
    v_invoice_id     INT;
    v_tenant_id      INT;
    v_invoice_net    NUMERIC(18,2);
    v_round_off      NUMERIC(18,2);
    v_other_charges  NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        v_invoice_id := OLD.purchase_id;
        v_tenant_id  := OLD.tenant_id;
    ELSE
        v_invoice_id := NEW.purchase_id;
        v_tenant_id  := NEW.tenant_id;
    END IF;

    SELECT net_amount, COALESCE(round_off, 0), COALESCE(other_charges, 0)
      INTO v_invoice_net, v_round_off, v_other_charges
      FROM purchase_invoice
     WHERE id = v_invoice_id AND tenant_id = v_tenant_id;

    -- Only validate if the header exists (allows orphan cleanup without error)
    IF v_invoice_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0)
      INTO v_sum_items
      FROM purchase_item
     WHERE purchase_id = v_invoice_id AND tenant_id = v_tenant_id;

    IF ABS((v_sum_items + v_other_charges + v_round_off) - v_invoice_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Purchase invoice % total mismatch. '
            'Items sum (%) + Other charges (%) + Rounding (%) vs Invoice net (%)',
            v_invoice_id, v_sum_items, v_other_charges, v_round_off, v_invoice_net;
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_validate_sales_return_total(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_validate_sales_return_total() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    sum_items    NUMERIC(18,2);
    v_return_id  INT;
    t_id         INT;
    return_net   NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        v_return_id := OLD.return_id;
        t_id        := OLD.tenant_id;
    ELSE
        v_return_id := NEW.return_id;
        t_id        := NEW.tenant_id;
    END IF;

    SELECT net_amount INTO return_net
      FROM sales_return
     WHERE id = v_return_id AND tenant_id = t_id;

    IF return_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items
      FROM sales_return_item
     WHERE return_id = v_return_id AND tenant_id = t_id;

    IF ABS(sum_items - return_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Sales return % total mismatch. '
            'Items sum (%) vs Return net (%)',
            v_return_id, sum_items, return_net;
    END IF;
    RETURN NULL;
END;
$$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: advance_order; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.advance_order (
    id integer NOT NULL,
    order_no character varying(50) NOT NULL,
    customer_id integer,
    customer_name character varying(255) NOT NULL,
    customer_phone character varying(30),
    doctor_name character varying(150),
    prescription_no character varying(100),
    required_by_date date,
    notes text,
    status character varying(40) DEFAULT 'PENDING'::character varying,
    advance_amount_paid numeric(12,2) DEFAULT 0,
    payment_mode character varying(50),
    converted_sale_id integer,
    created_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    estimated_total_amount numeric(12,2) DEFAULT 0,
    refund_date timestamp without time zone
);


--
-- Name: advance_order_activity_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.advance_order_activity_log (
    id bigint NOT NULL,
    advance_order_id integer,
    action character varying(50) NOT NULL,
    description text,
    performed_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: advance_order_activity_log_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.advance_order_activity_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: advance_order_activity_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.advance_order_activity_log_id_seq OWNED BY public.advance_order_activity_log.id;


--
-- Name: advance_order_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.advance_order_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: advance_order_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.advance_order_id_seq OWNED BY public.advance_order.id;


--
-- Name: advance_order_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.advance_order_item (
    id integer NOT NULL,
    advance_order_id integer,
    item_id integer,
    item_name character varying(255) NOT NULL,
    generic_name character varying(500),
    quantity integer DEFAULT 1 NOT NULL,
    reserved_quantity integer DEFAULT 0,
    procured_quantity integer DEFAULT 0,
    unit_mrp numeric(10,2) DEFAULT 0,
    item_status character varying(40) DEFAULT 'PENDING'::character varying,
    shortage_id integer,
    notes text,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: advance_order_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.advance_order_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: advance_order_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.advance_order_item_id_seq OWNED BY public.advance_order_item.id;


--
-- Name: advance_order_item_receipt; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.advance_order_item_receipt (
    id bigint NOT NULL,
    advance_order_id integer,
    advance_order_item_id integer,
    shortage_id integer,
    purchase_invoice_id integer,
    batch_id integer,
    batch_no character varying(100),
    expiry_date date,
    quantity_received integer DEFAULT 0 NOT NULL,
    vendor_id integer,
    tenant_id integer DEFAULT 1,
    received_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: advance_order_item_receipt_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.advance_order_item_receipt_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: advance_order_item_receipt_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.advance_order_item_receipt_id_seq OWNED BY public.advance_order_item_receipt.id;


--
-- Name: app_user; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.app_user (
    id integer NOT NULL,
    username character varying(50) NOT NULL,
    password_hash character varying(255) NOT NULL,
    full_name character varying(100) NOT NULL,
    role_id integer,
    email character varying(100),
    phone character varying(20),
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    password_changed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    session_version integer DEFAULT 1 NOT NULL,
    failed_attempts integer DEFAULT 0 NOT NULL,
    locked_until timestamp without time zone
);


--
-- Name: app_user_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.app_user_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: app_user_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.app_user_id_seq OWNED BY public.app_user.id;


--
-- Name: audit_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audit_log (
    id bigint NOT NULL,
    table_name character varying(100) NOT NULL,
    record_id integer,
    action character varying(20) NOT NULL,
    old_values jsonb,
    new_values jsonb,
    description text,
    user_id integer,
    username character varying(50),
    ip_address character varying(50),
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    previous_hash character varying(64),
    current_hash character varying(64)
);


--
-- Name: audit_log_archive; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audit_log_archive (
    id bigint NOT NULL,
    table_name character varying(100) NOT NULL,
    record_id integer,
    action character varying(20) NOT NULL,
    old_values jsonb,
    new_values jsonb,
    description text,
    user_id integer,
    username character varying(50),
    ip_address character varying(50),
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone,
    archived_fy_label character varying(20)
);


--
-- Name: audit_log_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.audit_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: audit_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.audit_log_id_seq OWNED BY public.audit_log.id;


--
-- Name: backup_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.backup_history (
    id integer NOT NULL,
    backup_type character varying(50) DEFAULT 'FULL'::character varying,
    backup_path character varying(500),
    file_size bigint,
    status character varying(20) DEFAULT 'SUCCESS'::character varying,
    created_by integer,
    notes text,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: backup_history_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.backup_history_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: backup_history_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.backup_history_id_seq OWNED BY public.backup_history.id;


--
-- Name: bank_reconciliation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.bank_reconciliation (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    statement_id integer NOT NULL,
    gl_voucher_line_id integer,
    transaction_date date NOT NULL,
    clearance_date date,
    description character varying(500),
    withdrawal numeric(18,4) DEFAULT 0,
    deposit numeric(18,4) DEFAULT 0,
    match_status character varying(20) DEFAULT 'UNMATCHED'::character varying,
    reference_no character varying(100)
);


--
-- Name: bank_reconciliation_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.bank_reconciliation_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: bank_reconciliation_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.bank_reconciliation_id_seq OWNED BY public.bank_reconciliation.id;


--
-- Name: bank_statement_import; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.bank_statement_import (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    gl_account_id integer NOT NULL,
    statement_date date NOT NULL,
    opening_balance numeric(18,4) DEFAULT 0 NOT NULL,
    closing_balance numeric(18,4) DEFAULT 0 NOT NULL,
    file_name character varying(255),
    status character varying(20) DEFAULT 'DRAFT'::character varying,
    imported_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    imported_by integer
);


--
-- Name: bank_statement_import_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.bank_statement_import_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: bank_statement_import_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.bank_statement_import_id_seq OWNED BY public.bank_statement_import.id;


--
-- Name: brand; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.brand (
    id integer NOT NULL,
    name character varying(255) NOT NULL,
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: brand_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.brand_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: brand_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.brand_id_seq OWNED BY public.brand.id;


--
-- Name: business_profile; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.business_profile (
    id integer NOT NULL,
    vertical character varying(30) DEFAULT 'PHARMACY'::character varying NOT NULL,
    business_name character varying(200) DEFAULT 'CredaERP Store'::character varying NOT NULL,
    tagline character varying(200),
    icon_emoji character varying(10) DEFAULT '🏪'::character varying,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: business_profile_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.business_profile_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: business_profile_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.business_profile_id_seq OWNED BY public.business_profile.id;


--
-- Name: category; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.category (
    id integer NOT NULL,
    name character varying(255) NOT NULL,
    parent_id integer,
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: category_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.category_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: category_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.category_id_seq OWNED BY public.category.id;


--
-- Name: company_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.company_settings (
    id integer NOT NULL,
    pharmacy_name character varying(200) DEFAULT 'CredaERP Store'::character varying NOT NULL,
    business_vertical character varying(30) DEFAULT 'PHARMACY'::character varying,
    address text,
    city character varying(100),
    state character varying(100) DEFAULT 'West Bengal'::character varying,
    pincode character varying(10),
    phone character varying(20),
    email character varying(100),
    website character varying(200),
    dl_no_1 character varying(100),
    dl_no_2 character varying(100),
    gstin character varying(50),
    fssai character varying(50),
    pan_no character varying(20),
    state_code character varying(5) DEFAULT '19'::character varying,
    logo_path character varying(500),
    invoice_prefix character varying(20) DEFAULT 'SALE-'::character varying,
    purchase_prefix character varying(20) DEFAULT 'PUR-'::character varying,
    return_prefix character varying(20) DEFAULT 'RET-'::character varying,
    financial_year_start integer DEFAULT 4,
    receipt_footer text DEFAULT 'Thank you for shopping with us!'::text,
    terms_conditions text,
    is_gst_registered boolean DEFAULT true,
    default_printer_name character varying(255),
    paper_size character varying(50) DEFAULT 'Thermal 80mm'::character varying,
    print_orientation character varying(20) DEFAULT 'AUTO'::character varying,
    print_font_size integer DEFAULT 11,
    is_silent_print boolean DEFAULT false,
    print_logo boolean DEFAULT true,
    print_gst boolean DEFAULT true,
    print_license boolean DEFAULT true,
    print_doctor boolean DEFAULT true,
    loyalty_enabled boolean DEFAULT true,
    loyalty_points_per_100 integer DEFAULT 1,
    loyalty_min_redeem_points integer DEFAULT 100,
    loyalty_value_per_point numeric(10,2) DEFAULT 1.00,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    mobile character varying(20),
    address_line_2 text,
    cin_no character varying(50),
    footer_message text,
    gst_no character varying(50),
    drug_license_no character varying(100),
    fssai_no character varying(50),
    ped_enabled boolean DEFAULT false,
    ped_provider character varying(100),
    ped_connection_mode character varying(50),
    ped_ip_address character varying(50),
    ped_config text,
    phonepe_merchant_id character varying(100),
    phonepe_terminal_id character varying(100),
    phonepe_salt_key character varying(255),
    phonepe_salt_index integer DEFAULT 0,
    e_invoice_enabled boolean DEFAULT false,
    gst_mode_enabled boolean DEFAULT true,
    rcm_enabled boolean DEFAULT false,
    auto_block_composition_itc boolean DEFAULT true,
    valuation_method character varying(20) DEFAULT 'WEIGHTED_AVERAGE'::character varying,
    is_composition_scheme boolean DEFAULT false,
    gemini_api_key character varying(256),
    gemini_model character varying(100)
);


--
-- Name: company_settings_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.company_settings_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: company_settings_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.company_settings_id_seq OWNED BY public.company_settings.id;


--
-- Name: cost_centre; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cost_centre (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    name character varying(150) NOT NULL,
    code character varying(50),
    parent_id integer,
    is_active boolean DEFAULT true,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: cost_centre_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cost_centre_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: cost_centre_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cost_centre_id_seq OWNED BY public.cost_centre.id;


--
-- Name: customer; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.customer (
    id integer NOT NULL,
    name character varying(100) NOT NULL,
    legal_name character varying(150),
    phone character varying(20),
    email character varying(100),
    address text,
    pincode character varying(10),
    doctor_name character varying(150),
    gst_no character varying(50),
    state_code character varying(2),
    gst_registration_type character varying(30) DEFAULT 'UNREGISTERED'::character varying,
    opening_balance numeric(12,2) DEFAULT 0,
    credit_limit numeric(10,2) DEFAULT 0,
    credit_balance numeric(10,2) DEFAULT 0.00,
    current_balance numeric(10,2) DEFAULT 0,
    loyalty_points integer DEFAULT 0,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    is_composition_vendor boolean DEFAULT false,
    is_registered boolean DEFAULT false
);


--
-- Name: customer_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.customer_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: customer_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.customer_id_seq OWNED BY public.customer.id;


--
-- Name: customer_ledger; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.customer_ledger (
    id integer NOT NULL,
    customer_id integer NOT NULL,
    transaction_date date DEFAULT CURRENT_DATE NOT NULL,
    transaction_type character varying(50) NOT NULL,
    reference_id integer,
    reference_no character varying(50),
    debit_amount numeric(18,4) DEFAULT 0 NOT NULL,
    credit_amount numeric(18,4) DEFAULT 0 NOT NULL,
    running_balance numeric(18,4) DEFAULT 0 NOT NULL,
    notes text,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    tenant_id integer DEFAULT 1 NOT NULL
);


--
-- Name: customer_ledger_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.customer_ledger_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: customer_ledger_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.customer_ledger_id_seq OWNED BY public.customer_ledger.id;


--
-- Name: customer_payment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.customer_payment (
    id integer NOT NULL,
    receipt_no character varying(50),
    customer_id integer,
    sales_invoice_id integer,
    payment_date date NOT NULL,
    amount numeric(12,2) NOT NULL,
    payment_mode character varying(50) NOT NULL,
    notes text,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: customer_payment_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.customer_payment_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: customer_payment_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.customer_payment_id_seq OWNED BY public.customer_payment.id;


--
-- Name: day_closure; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.day_closure (
    id integer NOT NULL,
    closure_date date NOT NULL,
    closed_by integer,
    closed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    opening_balance numeric(12,2) DEFAULT 0,
    system_cash numeric(12,2) DEFAULT 0,
    system_upi numeric(12,2) DEFAULT 0,
    system_card numeric(12,2) DEFAULT 0,
    system_total_expected numeric(12,2) DEFAULT 0,
    actual_cash_counted numeric(12,2) DEFAULT 0,
    cash_short_excess numeric(12,2) DEFAULT 0,
    notes text,
    status character varying(20) DEFAULT 'CLOSED'::character varying,
    opened_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    tenant_id integer DEFAULT 1,
    sales_count integer DEFAULT 0,
    sales_value numeric(12,2) DEFAULT 0,
    returns_count integer DEFAULT 0,
    returns_value numeric(12,2) DEFAULT 0,
    total_cgst numeric(12,2) DEFAULT 0,
    total_sgst numeric(12,2) DEFAULT 0,
    total_igst numeric(12,2) DEFAULT 0,
    outstanding_receivables numeric(12,2) DEFAULT 0,
    outstanding_payables numeric(12,2) DEFAULT 0,
    gross_profit numeric(12,2) DEFAULT 0,
    terminal_id character varying(50),
    denomination_json jsonb
);


--
-- Name: day_closure_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.day_closure_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: day_closure_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.day_closure_id_seq OWNED BY public.day_closure.id;


--
-- Name: day_closure_stock_snapshot; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.day_closure_stock_snapshot (
    id bigint NOT NULL,
    closure_id integer,
    item_id integer,
    batch_id integer,
    quantity numeric(12,2) NOT NULL,
    valuation numeric(14,2) DEFAULT 0,
    tenant_id integer DEFAULT 1,
    reserved_quantity numeric(12,2) DEFAULT 0,
    sellable_quantity numeric(12,2) DEFAULT 0,
    purchase_rate numeric(12,2) DEFAULT 0,
    total_cost_value numeric(14,2) DEFAULT 0
);


--
-- Name: day_closure_stock_snapshot_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.day_closure_stock_snapshot_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: day_closure_stock_snapshot_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.day_closure_stock_snapshot_id_seq OWNED BY public.day_closure_stock_snapshot.id;


--
-- Name: day_closure_tax_digest; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.day_closure_tax_digest (
    id integer NOT NULL,
    closure_id integer,
    total_taxable numeric(14,2) DEFAULT 0,
    total_cgst numeric(14,2) DEFAULT 0,
    total_sgst numeric(14,2) DEFAULT 0,
    total_igst numeric(14,2) DEFAULT 0,
    invoice_count integer DEFAULT 0,
    tenant_id integer DEFAULT 1
);


--
-- Name: day_closure_tax_digest_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.day_closure_tax_digest_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: day_closure_tax_digest_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.day_closure_tax_digest_id_seq OWNED BY public.day_closure_tax_digest.id;


--
-- Name: doctor; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.doctor (
    id integer NOT NULL,
    name character varying(150) NOT NULL,
    registration_no character varying(50),
    specialization character varying(100),
    phone character varying(20),
    email character varying(100),
    address text,
    clinic_name character varying(200),
    hospital character varying(200),
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: doctor_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.doctor_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: doctor_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.doctor_id_seq OWNED BY public.doctor.id;


--
-- Name: drug_schedule; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.drug_schedule (
    id integer NOT NULL,
    name character varying(50) NOT NULL,
    description text,
    warning_message text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: drug_schedule_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.drug_schedule_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: drug_schedule_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.drug_schedule_id_seq OWNED BY public.drug_schedule.id;


--
-- Name: einvoice_audit_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.einvoice_audit_log (
    id bigint NOT NULL,
    tenant_id integer NOT NULL,
    invoice_id integer NOT NULL,
    request_json text,
    response_json text,
    status character varying(20),
    error_message text,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: einvoice_audit_log_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.einvoice_audit_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: einvoice_audit_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.einvoice_audit_log_id_seq OWNED BY public.einvoice_audit_log.id;


--
-- Name: expiry_return; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.expiry_return (
    id integer NOT NULL,
    batch_id integer,
    item_id integer,
    quantity integer NOT NULL,
    mrp numeric(10,2) NOT NULL,
    total_value numeric(12,2) NOT NULL,
    vendor_id integer,
    credit_note_no character varying(100),
    remarks text,
    returned_by integer,
    return_date timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    tenant_id integer DEFAULT 1
);


--
-- Name: expiry_return_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.expiry_return_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: expiry_return_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.expiry_return_id_seq OWNED BY public.expiry_return.id;


--
-- Name: financial_year_closure; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.financial_year_closure (
    id integer NOT NULL,
    closure_date date NOT NULL,
    financial_year_label character varying(20) NOT NULL,
    item_count integer DEFAULT 0,
    total_quantity integer DEFAULT 0,
    total_cost_value numeric(14,2) DEFAULT 0,
    total_mrp_value numeric(14,2) DEFAULT 0,
    closed_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    status character varying(20) DEFAULT 'CLOSED'::character varying NOT NULL,
    fy_start_date date,
    fy_end_date date,
    total_customers_snapshot integer DEFAULT 0,
    total_vendors_snapshot integer DEFAULT 0,
    total_customer_outstanding numeric(14,2) DEFAULT 0,
    total_vendor_outstanding numeric(14,2) DEFAULT 0,
    annual_turnover numeric(14,2) DEFAULT 0,
    reopened_at timestamp without time zone,
    reopened_by integer,
    reopen_reason text
);


--
-- Name: financial_year_closure_balance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.financial_year_closure_balance (
    id integer NOT NULL,
    closure_id integer,
    entity_type character varying(20) NOT NULL,
    entity_id integer NOT NULL,
    entity_name character varying(200),
    opening_balance numeric(12,2) DEFAULT 0,
    closing_balance numeric(12,2) DEFAULT 0,
    credit_balance numeric(12,2) DEFAULT 0,
    tenant_id integer DEFAULT 1
);


--
-- Name: financial_year_closure_balance_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.financial_year_closure_balance_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: financial_year_closure_balance_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.financial_year_closure_balance_id_seq OWNED BY public.financial_year_closure_balance.id;


--
-- Name: financial_year_closure_batch; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.financial_year_closure_batch (
    id bigint NOT NULL,
    closure_id integer,
    item_id integer,
    batch_id integer,
    batch_no character varying(100),
    expiry_date date,
    quantity numeric(12,2) DEFAULT 0 NOT NULL,
    purchase_rate numeric(10,2) DEFAULT 0,
    mrp numeric(10,2) DEFAULT 0,
    cost_value numeric(14,2) DEFAULT 0,
    reserved_quantity numeric(12,2) DEFAULT 0,
    sellable_quantity numeric(12,2) DEFAULT 0,
    vendor_id integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: financial_year_closure_batch_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.financial_year_closure_batch_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: financial_year_closure_batch_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.financial_year_closure_batch_id_seq OWNED BY public.financial_year_closure_batch.id;


--
-- Name: financial_year_closure_gst; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.financial_year_closure_gst (
    id integer NOT NULL,
    closure_id integer,
    total_sales_taxable numeric(14,2) DEFAULT 0,
    total_sales_cgst numeric(14,2) DEFAULT 0,
    total_sales_sgst numeric(14,2) DEFAULT 0,
    total_sales_igst numeric(14,2) DEFAULT 0,
    total_sales_net numeric(14,2) DEFAULT 0,
    total_purchase_taxable numeric(14,2) DEFAULT 0,
    total_purchase_cgst numeric(14,2) DEFAULT 0,
    total_purchase_sgst numeric(14,2) DEFAULT 0,
    total_purchase_igst numeric(14,2) DEFAULT 0,
    total_purchase_net numeric(14,2) DEFAULT 0,
    total_sales_returns numeric(14,2) DEFAULT 0,
    total_purchase_returns numeric(14,2) DEFAULT 0,
    annual_turnover numeric(14,2) DEFAULT 0,
    itc_claimed numeric(14,2) DEFAULT 0,
    itc_available numeric(14,2) DEFAULT 0,
    invoice_count integer DEFAULT 0,
    return_count integer DEFAULT 0,
    tenant_id integer DEFAULT 1
);


--
-- Name: financial_year_closure_gst_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.financial_year_closure_gst_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: financial_year_closure_gst_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.financial_year_closure_gst_id_seq OWNED BY public.financial_year_closure_gst.id;


--
-- Name: financial_year_closure_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.financial_year_closure_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: financial_year_closure_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.financial_year_closure_id_seq OWNED BY public.financial_year_closure.id;


--
-- Name: financial_year_closure_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.financial_year_closure_item (
    id integer NOT NULL,
    closure_id integer,
    item_id integer,
    item_name character varying(255) NOT NULL,
    barcode character varying(100),
    quantity numeric(12,2) DEFAULT 0 NOT NULL,
    purchase_rate numeric(10,2) DEFAULT 0,
    selling_rate numeric(10,2) DEFAULT 0,
    mrp numeric(10,2) DEFAULT 0,
    cost_value numeric(14,2) DEFAULT 0,
    mrp_value numeric(14,2) DEFAULT 0,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: financial_year_closure_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.financial_year_closure_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: financial_year_closure_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.financial_year_closure_item_id_seq OWNED BY public.financial_year_closure_item.id;


--
-- Name: generic_content; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.generic_content (
    id integer NOT NULL,
    name character varying(500) NOT NULL,
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: generic_content_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.generic_content_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: generic_content_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.generic_content_id_seq OWNED BY public.generic_content.id;


--
-- Name: gl_account; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gl_account (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    code character varying(30) NOT NULL,
    name character varying(200) NOT NULL,
    account_type character varying(20) NOT NULL,
    parent_id integer,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gl_account_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gl_account_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gl_account_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gl_account_id_seq OWNED BY public.gl_account.id;


--
-- Name: gl_posting_failure; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gl_posting_failure (
    id integer NOT NULL,
    tenant_id integer NOT NULL,
    source_module character varying(50) NOT NULL,
    source_id integer NOT NULL,
    reference_no character varying(100),
    error_message text,
    voucher_type character varying(30),
    net_amount numeric(18,2),
    retry_count smallint DEFAULT 0,
    resolved boolean DEFAULT false,
    resolved_at timestamp without time zone,
    resolved_by integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gl_posting_failure_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gl_posting_failure_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gl_posting_failure_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gl_posting_failure_id_seq OWNED BY public.gl_posting_failure.id;


--
-- Name: gl_voucher; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gl_voucher (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    voucher_date date NOT NULL,
    voucher_type character varying(30) DEFAULT 'JOURNAL'::character varying NOT NULL,
    narration character varying(500),
    source_module character varying(40) NOT NULL,
    source_id integer NOT NULL,
    reference_no character varying(100),
    status character varying(20) DEFAULT 'POSTED'::character varying NOT NULL,
    created_by integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gl_voucher_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gl_voucher_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gl_voucher_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gl_voucher_id_seq OWNED BY public.gl_voucher.id;


--
-- Name: gl_voucher_line; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gl_voucher_line (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    voucher_id integer NOT NULL,
    line_no integer NOT NULL,
    account_id integer NOT NULL,
    debit numeric(18,4) DEFAULT 0 NOT NULL,
    credit numeric(18,4) DEFAULT 0 NOT NULL,
    notes character varying(300),
    cost_centre_id integer,
    CONSTRAINT chk_gl_voucher_line_debit_credit CHECK ((((debit > (0)::numeric) AND (credit = (0)::numeric)) OR ((credit > (0)::numeric) AND (debit = (0)::numeric))))
);


--
-- Name: gl_voucher_line_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gl_voucher_line_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gl_voucher_line_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gl_voucher_line_id_seq OWNED BY public.gl_voucher_line.id;


--
-- Name: gst_2b_import; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_2b_import (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1,
    gstin character varying(20),
    supplier_gstin character varying(20),
    invoice_no character varying(50),
    invoice_date date,
    taxable_value numeric(12,2) DEFAULT 0,
    cgst numeric(12,2) DEFAULT 0,
    sgst numeric(12,2) DEFAULT 0,
    igst numeric(12,2) DEFAULT 0,
    source_json text,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_2b_import_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_2b_import_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_2b_import_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_2b_import_id_seq OWNED BY public.gst_2b_import.id;


--
-- Name: gst_audit_trail; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_audit_trail (
    id bigint NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    tax_period character varying(10),
    change_type character varying(50) NOT NULL,
    affected_entity_type character varying(50),
    affected_entity_id integer,
    old_value jsonb,
    new_value jsonb,
    quantity_affected integer,
    notification_status character varying(30) DEFAULT 'UNREVIEWED'::character varying,
    change_reason text,
    changed_by integer,
    changed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    reviewed_by integer,
    reviewed_at timestamp without time zone
);


--
-- Name: gst_audit_trail_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_audit_trail_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_audit_trail_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_audit_trail_id_seq OWNED BY public.gst_audit_trail.id;


--
-- Name: gst_correction_action; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_correction_action (
    id integer NOT NULL,
    issue_id integer,
    action_taken character varying(100) NOT NULL,
    old_value text,
    new_value text,
    user_id integer,
    tenant_id integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_correction_action_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_correction_action_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_correction_action_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_correction_action_id_seq OWNED BY public.gst_correction_action.id;


--
-- Name: gst_filed_return; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_filed_return (
    id bigint NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    tax_period character varying(7) NOT NULL,
    return_type character varying(20) NOT NULL,
    arn character varying(64),
    filed_at timestamp without time zone,
    status character varying(30),
    payload jsonb NOT NULL,
    imported_by integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_filed_return_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_filed_return_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_filed_return_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_filed_return_id_seq OWNED BY public.gst_filed_return.id;


--
-- Name: gst_filing_period; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_filing_period (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    financial_year character varying(10),
    tax_period character varying(7) NOT NULL,
    return_frequency character varying(20) DEFAULT 'MONTHLY'::character varying,
    gstr1_status character varying(20) DEFAULT 'OPEN'::character varying,
    gstr3b_status character varying(20) DEFAULT 'OPEN'::character varying,
    portal_2b_imported_at timestamp without time zone,
    ims_imported_at timestamp without time zone,
    snapshot_locked boolean DEFAULT false,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    status character varying(50) DEFAULT 'OPEN'::character varying,
    opening_itc_balance numeric(15,2) DEFAULT 0,
    closing_itc_balance numeric(15,2) DEFAULT 0,
    arn character varying(100)
);


--
-- Name: gst_filing_period_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_filing_period_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_filing_period_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_filing_period_id_seq OWNED BY public.gst_filing_period.id;


--
-- Name: gst_filing_snapshot; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_filing_snapshot (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    tax_period character varying(7) NOT NULL,
    snapshot_type character varying(20) NOT NULL,
    payload jsonb NOT NULL,
    generated_by integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_filing_snapshot_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_filing_snapshot_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_filing_snapshot_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_filing_snapshot_id_seq OWNED BY public.gst_filing_snapshot.id;


--
-- Name: gst_gstr1_manual_row; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_gstr1_manual_row (
    id bigint NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    tax_period character varying(7) NOT NULL,
    section character varying(20) NOT NULL,
    source character varying(30) DEFAULT 'MANUAL_IMPORT'::character varying,
    payload jsonb NOT NULL,
    imported_by integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_gstr1_manual_row_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_gstr1_manual_row_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_gstr1_manual_row_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_gstr1_manual_row_id_seq OWNED BY public.gst_gstr1_manual_row.id;


--
-- Name: gst_portal_import_batch; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_portal_import_batch (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    tax_period character varying(7) NOT NULL,
    import_type character varying(30) NOT NULL,
    source_filename character varying(255),
    source_checksum character varying(128),
    status character varying(20) DEFAULT 'PROCESSING'::character varying,
    total_rows integer DEFAULT 0,
    imported_rows integer DEFAULT 0,
    error_rows integer DEFAULT 0,
    error_message text,
    imported_by integer,
    started_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    completed_at timestamp without time zone
);


--
-- Name: gst_portal_import_batch_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_portal_import_batch_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_portal_import_batch_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_portal_import_batch_id_seq OWNED BY public.gst_portal_import_batch.id;


--
-- Name: gst_portal_purchase_doc; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_portal_purchase_doc (
    id bigint NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    batch_id integer,
    tax_period character varying(7) NOT NULL,
    source_type character varying(20) NOT NULL,
    portal_section character varying(30),
    supplier_gstin character varying(20),
    supplier_name character varying(255),
    document_type character varying(20),
    document_number character varying(100),
    document_date date,
    pos_state_code character varying(5),
    is_reverse_charge boolean DEFAULT false,
    taxable_value numeric(14,2) DEFAULT 0,
    cgst_amount numeric(14,2) DEFAULT 0,
    sgst_amount numeric(14,2) DEFAULT 0,
    igst_amount numeric(14,2) DEFAULT 0,
    cess_amount numeric(14,2) DEFAULT 0,
    total_tax numeric(14,2) DEFAULT 0,
    total_value numeric(14,2) DEFAULT 0,
    itc_availability character varying(30),
    ims_action character varying(20),
    raw_payload text,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_portal_purchase_doc_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_portal_purchase_doc_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_portal_purchase_doc_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_portal_purchase_doc_id_seq OWNED BY public.gst_portal_purchase_doc.id;


--
-- Name: gst_reconciliation_action; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_reconciliation_action (
    id bigint NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    reconciliation_result_id bigint,
    action_type character varying(50) NOT NULL,
    action_note text,
    action_by integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_reconciliation_action_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_reconciliation_action_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_reconciliation_action_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_reconciliation_action_id_seq OWNED BY public.gst_reconciliation_action.id;


--
-- Name: gst_reconciliation_result; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_reconciliation_result (
    id bigint NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    tax_period character varying(7) NOT NULL,
    recon_type character varying(20) NOT NULL,
    purchase_invoice_id integer,
    sales_invoice_id integer,
    portal_purchase_doc_id bigint,
    match_key character varying(255),
    status character varying(30) NOT NULL,
    reason_code character varying(50),
    taxable_diff numeric(14,2) DEFAULT 0,
    tax_diff numeric(14,2) DEFAULT 0,
    invoice_value_diff numeric(14,2) DEFAULT 0,
    action_required character varying(50),
    reviewed_by integer,
    reviewed_at timestamp without time zone,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_reconciliation_result_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_reconciliation_result_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_reconciliation_result_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_reconciliation_result_id_seq OWNED BY public.gst_reconciliation_result.id;


--
-- Name: gst_return_snapshot; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_return_snapshot (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    gstin text NOT NULL,
    period text NOT NULL,
    type text NOT NULL,
    json_data text NOT NULL,
    status text DEFAULT 'DRAFT'::text NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_return_snapshot_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_return_snapshot_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_return_snapshot_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_return_snapshot_id_seq OWNED BY public.gst_return_snapshot.id;


--
-- Name: gst_upload_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_upload_log (
    id integer NOT NULL,
    tenant_id integer DEFAULT 1 NOT NULL,
    gstin text NOT NULL,
    period text NOT NULL,
    type text NOT NULL,
    status text DEFAULT 'PENDING'::text NOT NULL,
    reference_id text,
    error_json text,
    retry_count integer DEFAULT 0,
    last_retry_at timestamp without time zone,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gst_upload_log_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_upload_log_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_upload_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_upload_log_id_seq OWNED BY public.gst_upload_log.id;


--
-- Name: gst_validation_issue; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.gst_validation_issue (
    id integer NOT NULL,
    issue_type character varying(50) NOT NULL,
    severity character varying(20) NOT NULL,
    invoice_type character varying(20),
    invoice_id integer,
    reference_no character varying(50),
    message text NOT NULL,
    status character varying(20) DEFAULT 'OPEN'::character varying,
    tax_period character varying(7) NOT NULL,
    tenant_id integer NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    resolved_at timestamp without time zone,
    resolved_by integer
);


--
-- Name: gst_validation_issue_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.gst_validation_issue_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gst_validation_issue_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gst_validation_issue_id_seq OWNED BY public.gst_validation_issue.id;


--
-- Name: gstr1_materialized_cache; Type: TABLE; Schema: public; Owner: -
--

CREATE UNLOGGED TABLE public.gstr1_materialized_cache (
    id integer NOT NULL,
    tenant_id integer NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    section character varying(50),
    invoice_no character varying(100),
    invoice_date date,
    gstin character varying(20),
    recipient_name character varying(255),
    pos_state_code character varying(10),
    supply_nature character varying(100),
    rate numeric(10,2),
    taxable_value numeric(15,2),
    total_cgst numeric(15,2),
    total_sgst numeric(15,2),
    total_igst numeric(15,2),
    total_tax numeric(15,2),
    total_value numeric(15,2),
    total_invoice_value numeric(15,2),
    reverse_charge boolean,
    invoice_type character varying(50),
    document_type character varying(50),
    original_invoice_no character varying(100),
    original_invoice_date date,
    document_count integer,
    cess_amount numeric(15,2),
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: gstr1_materialized_cache_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE UNLOGGED SEQUENCE public.gstr1_materialized_cache_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: gstr1_materialized_cache_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.gstr1_materialized_cache_id_seq OWNED BY public.gstr1_materialized_cache.id;


--
-- Name: h1_dispensing_register; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.h1_dispensing_register (
    id integer NOT NULL,
    sale_invoice_id integer,
    item_id integer,
    item_name character varying(200) NOT NULL,
    batch_no character varying(100),
    quantity integer NOT NULL,
    customer_id integer,
    customer_name character varying(150),
    customer_phone character varying(20),
    customer_address text,
    doctor_name character varying(150),
    doctor_registration_no character varying(50),
    doctor_address text,
    dispensed_by integer,
    dispensed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    notes text,
    record_status character varying(20) DEFAULT 'Active'::character varying,
    voided_at timestamp without time zone,
    void_reason text,
    tenant_id integer DEFAULT 1
);


--
-- Name: h1_dispensing_register_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.h1_dispensing_register_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: h1_dispensing_register_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.h1_dispensing_register_id_seq OWNED BY public.h1_dispensing_register.id;


--
-- Name: held_sale; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.held_sale (
    id integer NOT NULL,
    hold_no character varying(50) NOT NULL,
    customer_id integer,
    customer_name character varying(255),
    customer_phone character varying(20),
    doctor_name character varying(255),
    payment_mode character varying(30) DEFAULT 'Cash'::character varying,
    applied_credit_note_no character varying(50),
    applied_credit_amount numeric(12,2) DEFAULT 0,
    item_count integer DEFAULT 0,
    total_amount numeric(12,2) DEFAULT 0,
    notes text,
    created_by integer,
    tenant_id integer DEFAULT 1,
    held_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: held_sale_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.held_sale_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: held_sale_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.held_sale_id_seq OWNED BY public.held_sale.id;


--
-- Name: held_sale_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.held_sale_item (
    id integer NOT NULL,
    held_sale_id integer,
    variant_id integer,
    item_id integer,
    batch_id integer,
    item_name character varying(255) NOT NULL,
    generic_name character varying(500),
    batch_no character varying(100),
    hsn_code character varying(50),
    expiry_date date,
    quantity integer DEFAULT 1 NOT NULL,
    loose_quantity integer DEFAULT 0,
    unit_ratio numeric(10,2) DEFAULT 1,
    is_loose boolean DEFAULT false,
    free_quantity integer DEFAULT 0,
    mrp numeric(10,2) DEFAULT 0,
    item_price numeric(10,2) DEFAULT 0,
    discount_percent numeric(10,2) DEFAULT 0,
    discount_amount numeric(10,2) DEFAULT 0,
    taxable_value numeric(12,2) DEFAULT 0,
    tax_percent numeric(10,2) DEFAULT 0,
    cgst_amount numeric(10,2) DEFAULT 0,
    sgst_amount numeric(10,2) DEFAULT 0,
    tax_amount numeric(10,2) DEFAULT 0,
    net_amount numeric(12,2) DEFAULT 0,
    purchase_rate numeric(10,2) DEFAULT 0,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: held_sale_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.held_sale_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: held_sale_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.held_sale_item_id_seq OWNED BY public.held_sale_item.id;


--
-- Name: held_sale_payment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.held_sale_payment (
    id integer NOT NULL,
    held_sale_id integer,
    line_no integer DEFAULT 1 NOT NULL,
    payment_mode character varying(50) NOT NULL,
    amount numeric(12,2) NOT NULL,
    transaction_id character varying(100),
    terminal_id character varying(100),
    payment_response text,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: held_sale_payment_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.held_sale_payment_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: held_sale_payment_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.held_sale_payment_id_seq OWNED BY public.held_sale_payment.id;


--
-- Name: inventory_ledger; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.inventory_ledger (
    id bigint NOT NULL,
    item_id integer NOT NULL,
    batch_id integer,
    variant_id integer,
    batch_no character varying(100),
    transaction_type character varying(50) NOT NULL,
    reference_no character varying(100),
    quantity_change integer NOT NULL,
    user_id integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    unit_cost numeric(12,2) DEFAULT 0,
    total_value numeric(14,2) DEFAULT 0
);


--
-- Name: inventory_ledger_archive; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.inventory_ledger_archive (
    id bigint NOT NULL,
    item_id integer NOT NULL,
    batch_id integer,
    variant_id integer,
    batch_no character varying(100),
    transaction_type character varying(50) NOT NULL,
    reference_no character varying(100),
    quantity_change integer NOT NULL,
    user_id integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone,
    archived_fy_label character varying(20)
);


--
-- Name: inventory_ledger_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.inventory_ledger_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: inventory_ledger_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.inventory_ledger_id_seq OWNED BY public.inventory_ledger.id;


--
-- Name: invoice_counter; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.invoice_counter (
    id integer NOT NULL,
    counter_type character varying(20) NOT NULL,
    financial_year character varying(10) NOT NULL,
    last_number integer DEFAULT 0 NOT NULL,
    prefix character varying(20) DEFAULT 'SALE-'::character varying NOT NULL,
    tenant_id integer DEFAULT 1
);


--
-- Name: invoice_counter_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.invoice_counter_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: invoice_counter_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.invoice_counter_id_seq OWNED BY public.invoice_counter.id;


--
-- Name: item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.item (
    id integer NOT NULL,
    name character varying(255) NOT NULL,
    barcode character varying(100),
    generic_name character varying(500),
    hsn_code character varying(50),
    brand_id integer,
    category_id integer,
    manufacturer_id integer,
    unit_id integer,
    tax_id integer,
    drug_schedule_id integer,
    rack_id integer,
    item_group_id integer,
    reorder_level integer DEFAULT 10,
    current_stock integer DEFAULT 0 NOT NULL,
    mrp numeric(10,2) NOT NULL,
    purchase_rate numeric(10,2) NOT NULL,
    selling_rate numeric(10,2) NOT NULL,
    ratio numeric(10,2) DEFAULT 1.00 NOT NULL,
    is_loose_sale boolean DEFAULT false,
    net_content character varying(50),
    markup_percentage numeric(5,2),
    note text,
    is_prescription_required boolean DEFAULT false,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    color character varying(50),
    size character varying(50),
    style_code character varying(50),
    material character varying(100),
    gender character varying(50),
    cess_percent numeric(9,4) DEFAULT 0,
    weighted_average_cost numeric(12,2) DEFAULT 0,
    image_path character varying(500),
    CONSTRAINT item_current_stock_check CHECK ((current_stock >= 0)),
    CONSTRAINT item_current_stock_nonnegative CHECK ((current_stock >= 0)),
    CONSTRAINT item_ratio_check CHECK ((ratio > (0)::numeric)),
    CONSTRAINT item_ratio_positive CHECK ((ratio > (0)::numeric))
);


--
-- Name: item_analytics; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.item_analytics (
    item_id integer NOT NULL,
    tenant_id integer NOT NULL,
    average_daily_sales numeric(10,4) DEFAULT 0,
    days_of_cover numeric(10,2) DEFAULT 999,
    inventory_risk character varying(50) DEFAULT 'Low'::character varying,
    suggested_reorder numeric(12,2) DEFAULT 0,
    last_updated timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: item_batch; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.item_batch (
    id integer NOT NULL,
    item_id integer NOT NULL,
    batch_no character varying(100) NOT NULL,
    expiry_date date,
    quantity integer DEFAULT 0 NOT NULL,
    purchase_rate numeric(18,4) NOT NULL,
    mrp numeric(10,2) NOT NULL,
    vendor_id integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT item_batch_quantity_check CHECK ((quantity >= 0)),
    CONSTRAINT item_batch_quantity_nonnegative CHECK ((quantity >= 0))
);


--
-- Name: item_batch_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.item_batch_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: item_batch_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.item_batch_id_seq OWNED BY public.item_batch.id;


--
-- Name: item_group; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.item_group (
    id integer NOT NULL,
    name character varying(255) NOT NULL,
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: item_group_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.item_group_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: item_group_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.item_group_id_seq OWNED BY public.item_group.id;


--
-- Name: item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.item_id_seq OWNED BY public.item.id;


--
-- Name: item_variant; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.item_variant (
    id integer NOT NULL,
    item_id integer,
    sku character varying(100),
    color character varying(50),
    size character varying(50),
    variant_name character varying(100),
    barcode character varying(100),
    mrp numeric(10,2),
    selling_rate numeric(10,2),
    purchase_rate numeric(10,2),
    current_stock integer DEFAULT 0,
    reorder_level integer DEFAULT 0,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT item_variant_current_stock_check CHECK ((current_stock >= 0))
);


--
-- Name: item_variant_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.item_variant_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: item_variant_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.item_variant_id_seq OWNED BY public.item_variant.id;


--
-- Name: license_info; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.license_info (
    id integer NOT NULL,
    license_key text NOT NULL,
    pharmacy_name character varying(200),
    activation_date date,
    expiry_date date NOT NULL,
    hardware_fingerprint character varying(64),
    license_type character varying(20) DEFAULT 'STANDARD'::character varying,
    max_users integer DEFAULT 5,
    last_validated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    tenant_id integer DEFAULT 1,
    last_notified_milestone integer DEFAULT '-1'::integer
);


--
-- Name: license_info_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.license_info_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: license_info_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.license_info_id_seq OWNED BY public.license_info.id;


--
-- Name: manufacturer; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.manufacturer (
    id integer NOT NULL,
    name character varying(255) NOT NULL,
    contact_person character varying(100),
    phone character varying(20),
    email character varying(100),
    address text,
    gst_no character varying(50),
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: manufacturer_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.manufacturer_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: manufacturer_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.manufacturer_id_seq OWNED BY public.manufacturer.id;


--
-- Name: narcotics_register; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.narcotics_register (
    id integer NOT NULL,
    sale_invoice_id integer,
    item_id integer,
    item_name character varying(200),
    batch_no character varying(100),
    quantity integer NOT NULL,
    customer_id integer,
    customer_name character varying(100),
    customer_address text,
    doctor_name character varying(150) NOT NULL,
    doctor_registration_no character varying(50),
    doctor_address text,
    prescription_date date,
    dispensed_by integer,
    dispensed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    notes text,
    record_status character varying(20) DEFAULT 'Active'::character varying,
    voided_at timestamp without time zone,
    void_reason text,
    tenant_id integer DEFAULT 1
);


--
-- Name: narcotics_register_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.narcotics_register_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: narcotics_register_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.narcotics_register_id_seq OWNED BY public.narcotics_register.id;


--
-- Name: purchase_invoice; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.purchase_invoice (
    id integer NOT NULL,
    invoice_no character varying(50) NOT NULL,
    vendor_invoice_no character varying(50),
    vendor_id integer,
    invoice_date date NOT NULL,
    place_of_supply_state_code character varying(2),
    is_reverse_charge boolean DEFAULT false,
    filing_period character varying(7),
    total_amount numeric(12,2) NOT NULL,
    discount_percent numeric(5,2) DEFAULT 0,
    discount_amount numeric(10,2) DEFAULT 0,
    tax_amount numeric(12,2) DEFAULT 0,
    cgst_amount numeric(12,2) DEFAULT 0,
    sgst_amount numeric(12,2) DEFAULT 0,
    igst_amount numeric(12,2) DEFAULT 0,
    other_charges numeric(12,2) DEFAULT 0,
    other_charges_reason text,
    net_amount numeric(12,2) NOT NULL,
    round_off numeric(12,2) DEFAULT 0,
    payment_mode character varying(50),
    payment_status character varying(50) DEFAULT 'Pending'::character varying,
    paid_amount numeric(12,2) DEFAULT 0,
    balance_amount numeric(12,2) DEFAULT 0,
    notes text,
    created_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    itc_eligibility character varying(30) DEFAULT 'ELIGIBLE'::character varying,
    vendor_einvoice_irn character varying(100),
    locked boolean DEFAULT false,
    supplier_gstin character varying(15),
    itc_claim_status character varying(20) DEFAULT 'PENDING'::character varying,
    vendor_gstin_at_entry character varying(20),
    vendor_type_at_entry character varying(30),
    gst_applicable boolean DEFAULT true,
    rcm_applicable boolean DEFAULT false,
    rcm_tax_payable numeric(14,2) DEFAULT 0,
    itc_eligible boolean DEFAULT true,
    itc_blocked_reason character varying(100),
    purchase_category character varying(50),
    is_amendment boolean DEFAULT false,
    original_invoice_no character varying(100),
    original_invoice_date date
);


--
-- Name: purchase_invoice_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.purchase_invoice_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: purchase_invoice_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.purchase_invoice_id_seq OWNED BY public.purchase_invoice.id;


--
-- Name: purchase_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.purchase_item (
    id integer NOT NULL,
    purchase_id integer,
    item_id integer,
    batch_id integer,
    variant_id integer,
    item_name character varying(200),
    batch_no character varying(100),
    expiry_date date,
    quantity integer NOT NULL,
    loose_quantity integer DEFAULT 0,
    free_quantity integer DEFAULT 0,
    unit_ratio numeric(10,2) DEFAULT 1,
    rate numeric(10,2) NOT NULL,
    purchase_rate numeric(18,4) DEFAULT 0,
    mrp numeric(10,2) DEFAULT 0,
    discount_percent numeric(5,2) DEFAULT 0,
    discount_amount numeric(10,2) DEFAULT 0,
    tax_percent numeric(5,2) DEFAULT 0,
    cgst_amount numeric(10,2) DEFAULT 0,
    sgst_amount numeric(10,2) DEFAULT 0,
    igst_amount numeric(10,2) DEFAULT 0,
    is_interstate boolean DEFAULT false,
    tax_amount numeric(10,2) DEFAULT 0,
    net_amount numeric(10,2) NOT NULL,
    scheme_discount_percent numeric(5,2) DEFAULT 0,
    tenant_id integer DEFAULT 1,
    itc_blocked_reason character varying(100),
    blocked_reason character varying(200),
    taxable_value numeric(18,4) DEFAULT 0,
    hsn_code character varying(15),
    itc_eligibility character varying(30) DEFAULT 'ELIGIBLE'::character varying,
    landed_cost numeric(18,4) DEFAULT 0,
    cess_amount numeric(14,4) DEFAULT 0,
    CONSTRAINT check_purchase_item_tax_components CHECK ((abs((((cgst_amount + sgst_amount) + igst_amount) - tax_amount)) < 0.01))
);


--
-- Name: purchase_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.purchase_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: purchase_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.purchase_item_id_seq OWNED BY public.purchase_item.id;


--
-- Name: purchase_return; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.purchase_return (
    id integer NOT NULL,
    return_no character varying(50) NOT NULL,
    purchase_id integer,
    vendor_id integer,
    return_date timestamp without time zone NOT NULL,
    total_amount numeric(12,2) DEFAULT 0 NOT NULL,
    tax_amount numeric(12,2) DEFAULT 0,
    cgst_amount numeric(12,2) DEFAULT 0,
    sgst_amount numeric(12,2) DEFAULT 0,
    igst_amount numeric(12,2) DEFAULT 0,
    net_amount numeric(12,2) DEFAULT 0 NOT NULL,
    round_off numeric(12,2) DEFAULT 0,
    document_type character varying(30) DEFAULT 'Purchase Return'::character varying NOT NULL,
    issue_type character varying(50),
    claim_status character varying(30) DEFAULT 'Processed'::character varying,
    reason text,
    inventory_updated boolean DEFAULT true,
    financial_impact_applied boolean DEFAULT false,
    created_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    locked boolean DEFAULT false
);


--
-- Name: purchase_return_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.purchase_return_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: purchase_return_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.purchase_return_id_seq OWNED BY public.purchase_return.id;


--
-- Name: purchase_return_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.purchase_return_item (
    id integer NOT NULL,
    return_id integer,
    purchase_item_id integer,
    variant_id integer,
    item_id integer,
    batch_id integer,
    batch_no character varying(100),
    quantity integer NOT NULL,
    loose_quantity integer DEFAULT 0,
    unit_ratio numeric(10,2) DEFAULT 1,
    free_quantity integer DEFAULT 0,
    rate numeric(18,4) DEFAULT 0 NOT NULL,
    discount_amount numeric(10,2) DEFAULT 0,
    taxable_value numeric(18,4) DEFAULT 0,
    tax_percent numeric(5,2) DEFAULT 0,
    tax_amount numeric(10,2) DEFAULT 0,
    cgst_amount numeric(10,2) DEFAULT 0,
    sgst_amount numeric(10,2) DEFAULT 0,
    igst_amount numeric(10,2) DEFAULT 0,
    net_amount numeric(10,2) DEFAULT 0 NOT NULL,
    tenant_id integer DEFAULT 1,
    cess_amount numeric(14,4) DEFAULT 0
);


--
-- Name: purchase_return_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.purchase_return_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: purchase_return_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.purchase_return_item_id_seq OWNED BY public.purchase_return_item.id;


--
-- Name: rack; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.rack (
    id integer NOT NULL,
    name character varying(255) NOT NULL,
    location character varying(200),
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: rack_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.rack_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: rack_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.rack_id_seq OWNED BY public.rack.id;


--
-- Name: role; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.role (
    id integer NOT NULL,
    name character varying(50) NOT NULL,
    description character varying(200),
    tenant_id integer DEFAULT 1
);


--
-- Name: role_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.role_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: role_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.role_id_seq OWNED BY public.role.id;


--
-- Name: sales_invoice; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sales_invoice (
    id integer NOT NULL,
    invoice_no character varying(50) NOT NULL,
    customer_id integer,
    doctor_id integer,
    doctor_name character varying(150),
    invoice_date timestamp without time zone NOT NULL,
    document_type character varying(30) DEFAULT 'INV'::character varying,
    supply_type character varying(30) DEFAULT 'B2C'::character varying,
    place_of_supply_state_code character varying(2),
    is_reverse_charge boolean DEFAULT false,
    filing_period character varying(7),
    total_amount numeric(18,4) NOT NULL,
    discount_percent numeric(5,2) DEFAULT 0,
    discount_amount numeric(10,2) DEFAULT 0,
    taxable_amount numeric(18,4) DEFAULT 0,
    tax_amount numeric(18,4) DEFAULT 0,
    cgst_amount numeric(18,4) DEFAULT 0,
    sgst_amount numeric(18,4) DEFAULT 0,
    net_amount numeric(18,4) NOT NULL,
    round_off numeric(12,2) DEFAULT 0,
    payment_mode character varying(50) NOT NULL,
    payment_status character varying(50) DEFAULT 'Paid'::character varying,
    billing_mode character varying(20) DEFAULT 'NORMAL'::character varying,
    sales_channel character varying(20) DEFAULT 'RETAIL'::character varying,
    credit_due_date date,
    status character varying(20) DEFAULT 'Active'::character varying,
    applied_credit_note_no character varying(100),
    applied_credit_amount numeric(12,2) DEFAULT 0,
    reissued_credit_note_no character varying(100),
    reissued_credit_amount numeric(12,2) DEFAULT 0,
    paid_amount numeric(18,4) DEFAULT 0,
    balance_amount numeric(18,4) DEFAULT 0,
    cash_received numeric(18,2) DEFAULT 0,
    change_due numeric(18,2) DEFAULT 0,
    loyalty_points_redeemed integer DEFAULT 0,
    loyalty_amount_redeemed numeric(12,2) DEFAULT 0,
    transaction_id character varying(100),
    terminal_id character varying(100),
    payment_response text,
    notes text,
    created_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    igst_amount numeric(18,4) DEFAULT 0,
    einvoice_irn character varying(100),
    einvoice_qr_data text,
    einvoice_status character varying(30) DEFAULT 'PENDING'::character varying,
    einvoice_generated_at timestamp without time zone,
    eway_bill_no character varying(20),
    vehicle_no character varying(20),
    transporter_name character varying(100),
    transporter_gstin character varying(20),
    recipient_email character varying(100),
    recipient_mobile character varying(20),
    supply_date_time timestamp without time zone,
    locked boolean DEFAULT false,
    irn_status text DEFAULT 'PENDING'::text,
    irn_error_msg text,
    irn_retry_count integer DEFAULT 0,
    last_retry_at timestamp without time zone,
    is_amendment boolean DEFAULT false,
    original_invoice_no character varying(100),
    original_invoice_date date,
    irn character varying(100),
    ack_no character varying(100),
    ack_date timestamp without time zone,
    signed_qr_code text,
    transporter_id character varying(50),
    distance integer,
    exchange_linked_invoice_id integer,
    assistant_request_id uuid,
    CONSTRAINT chk_sales_invoice_status CHECK (((status)::text = ANY ((ARRAY['Active'::character varying, 'Cancelled'::character varying, 'Draft'::character varying, 'Returned'::character varying])::text[])))
);


--
-- Name: sales_invoice_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.sales_invoice_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: sales_invoice_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.sales_invoice_id_seq OWNED BY public.sales_invoice.id;


--
-- Name: sales_invoice_payment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sales_invoice_payment (
    id integer NOT NULL,
    sales_invoice_id integer,
    line_no integer DEFAULT 1 NOT NULL,
    payment_mode character varying(50) NOT NULL,
    amount numeric(12,2) NOT NULL,
    transaction_id character varying(100),
    terminal_id character varying(100),
    payment_response text,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: sales_invoice_payment_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.sales_invoice_payment_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: sales_invoice_payment_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.sales_invoice_payment_id_seq OWNED BY public.sales_invoice_payment.id;


--
-- Name: sales_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sales_item (
    id integer NOT NULL,
    sales_id integer,
    item_id integer,
    batch_id integer,
    variant_id integer,
    batch_no character varying(100),
    hsn_code character varying(15),
    expiry_date date,
    quantity integer NOT NULL,
    loose_quantity integer DEFAULT 0,
    unit_ratio numeric(10,2) DEFAULT 1,
    rate numeric(10,2) NOT NULL,
    mrp numeric(10,2) DEFAULT 0,
    item_price numeric(10,2) DEFAULT 0,
    purchase_rate numeric(18,4) DEFAULT 0,
    discount_percent numeric(5,2) DEFAULT 0,
    discount_amount numeric(10,2) DEFAULT 0,
    tax_percent numeric(5,2) DEFAULT 0,
    gst_supply_category character varying(20) DEFAULT 'TAXABLE'::character varying,
    taxable_value numeric(18,4) DEFAULT 0,
    tax_amount numeric(18,4) DEFAULT 0,
    cgst_amount numeric(18,4) DEFAULT 0,
    sgst_amount numeric(18,4) DEFAULT 0,
    net_amount numeric(18,4) NOT NULL,
    free_quantity integer DEFAULT 0,
    scheme_discount_percent numeric(5,2) DEFAULT 0,
    tenant_id integer DEFAULT 1,
    igst_amount numeric(18,4) DEFAULT 0,
    is_interstate boolean DEFAULT false,
    purchase_rate_at_sale numeric(18,4),
    cess_amount numeric(14,4) DEFAULT 0,
    CONSTRAINT check_sales_item_tax_components CHECK ((abs((((cgst_amount + sgst_amount) + igst_amount) - tax_amount)) < 0.01))
);


--
-- Name: sales_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.sales_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: sales_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.sales_item_id_seq OWNED BY public.sales_item.id;


--
-- Name: sales_return; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sales_return (
    id integer NOT NULL,
    return_no character varying(50) NOT NULL,
    sales_id integer,
    return_date timestamp without time zone NOT NULL,
    total_amount numeric(18,4) DEFAULT 0 NOT NULL,
    tax_amount numeric(18,4) DEFAULT 0,
    cgst_amount numeric(18,4) DEFAULT 0,
    sgst_amount numeric(18,4) DEFAULT 0,
    net_amount numeric(18,4) DEFAULT 0 NOT NULL,
    round_off numeric(12,2) DEFAULT 0,
    reason text,
    redeemable_amount numeric(18,4),
    refund_mode character varying(50),
    refund_amount numeric(18,4),
    credit_status character varying(20) DEFAULT 'Available'::character varying,
    created_by integer,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    igst_amount numeric(18,4) DEFAULT 0,
    return_reason character varying(50),
    return_type character varying(30) DEFAULT 'FULL'::character varying,
    locked boolean DEFAULT false
);


--
-- Name: sales_return_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.sales_return_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: sales_return_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.sales_return_id_seq OWNED BY public.sales_return.id;


--
-- Name: sales_return_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sales_return_item (
    id integer NOT NULL,
    return_id integer,
    sales_item_id integer,
    variant_id integer,
    item_id integer,
    batch_id integer,
    batch_no character varying(100),
    quantity integer NOT NULL,
    loose_quantity integer DEFAULT 0,
    unit_ratio numeric(10,2) DEFAULT 1,
    free_quantity integer DEFAULT 0,
    rate numeric(10,2) DEFAULT 0 NOT NULL,
    price numeric(10,2) DEFAULT 0,
    discount_amount numeric(10,2) DEFAULT 0,
    taxable_value numeric(18,4) DEFAULT 0,
    tax_percent numeric(5,2) DEFAULT 0,
    gst_supply_category character varying(20) DEFAULT 'TAXABLE'::character varying,
    tax_amount numeric(18,4) DEFAULT 0,
    cgst_amount numeric(18,4) DEFAULT 0,
    sgst_amount numeric(18,4) DEFAULT 0,
    igst_amount numeric(18,4) DEFAULT 0,
    net_amount numeric(18,4) DEFAULT 0 NOT NULL,
    tenant_id integer DEFAULT 1,
    cess_amount numeric(14,4) DEFAULT 0
);


--
-- Name: sales_return_item_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.sales_return_item_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: sales_return_item_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.sales_return_item_id_seq OWNED BY public.sales_return_item.id;


--
-- Name: shortage; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.shortage (
    id integer NOT NULL,
    item_id integer,
    requested_qty integer DEFAULT 1,
    fulfilled_qty integer DEFAULT 0,
    vendor_id integer,
    order_ref character varying(50),
    ordered_at timestamp without time zone,
    fulfilled_at timestamp without time zone,
    fulfilled_purchase_invoice_id integer,
    status character varying(30) DEFAULT 'Pending'::character varying,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP
);


--
-- Name: shortage_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.shortage_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: shortage_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.shortage_id_seq OWNED BY public.shortage.id;


--
-- Name: stock_adjustment_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.stock_adjustment_log (
    id integer NOT NULL,
    batch_id integer,
    variant_id integer,
    item_id integer,
    old_quantity integer NOT NULL,
    new_quantity integer NOT NULL,
    difference integer NOT NULL,
    reason text,
    reference character varying(100),
    adjusted_by integer,
    adjustment_date timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    tenant_id integer DEFAULT 1
);


--
-- Name: stock_adjustment_log_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.stock_adjustment_log_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: stock_adjustment_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.stock_adjustment_log_id_seq OWNED BY public.stock_adjustment_log.id;


--
-- Name: tax; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tax (
    id integer NOT NULL,
    name character varying(50) NOT NULL,
    percentage numeric(5,2) NOT NULL,
    tax_type character varying(20) DEFAULT 'TAXABLE'::character varying,
    is_default boolean DEFAULT false,
    description text,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    effective_from date,
    effective_to date
);


--
-- Name: tax_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.tax_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: tax_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.tax_id_seq OWNED BY public.tax.id;


--
-- Name: unit; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.unit (
    id integer NOT NULL,
    unit_code character varying(20),
    name character varying(50) NOT NULL,
    symbol character varying(10),
    description text,
    is_loose_unit boolean DEFAULT false,
    is_packing_unit boolean DEFAULT false,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    uqc_code character varying(10)
);


--
-- Name: unit_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.unit_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: unit_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.unit_id_seq OWNED BY public.unit.id;


--
-- Name: vendor; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vendor (
    id integer NOT NULL,
    name character varying(100) NOT NULL,
    legal_name character varying(150),
    contact_person character varying(100),
    phone character varying(20) NOT NULL,
    email character varying(100),
    address text,
    gst_no character varying(50),
    state_code character varying(2),
    gst_registration_type character varying(30) DEFAULT 'UNREGISTERED'::character varying,
    registration_no character varying(50),
    opening_balance numeric(12,2) DEFAULT 0,
    outstanding_balance numeric(12,2) DEFAULT 0,
    credit_limit numeric(12,2) DEFAULT 0,
    is_active boolean DEFAULT true,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    composition_rate numeric(5,2),
    vendor_type character varying(30) DEFAULT 'REGULAR'::character varying,
    itc_blocked boolean DEFAULT false,
    rcm_applicable_categories text,
    is_registered boolean DEFAULT false
);


--
-- Name: vendor_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.vendor_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: vendor_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.vendor_id_seq OWNED BY public.vendor.id;


--
-- Name: vendor_ledger; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vendor_ledger (
    id integer NOT NULL,
    tenant_id integer NOT NULL,
    vendor_id integer NOT NULL,
    transaction_date date NOT NULL,
    transaction_type character varying(50) NOT NULL,
    reference_id integer,
    reference_no character varying(100),
    debit_amount numeric(18,2) DEFAULT 0,
    credit_amount numeric(18,2) DEFAULT 0,
    running_balance numeric(18,2) DEFAULT 0,
    notes text,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    created_by integer
);


--
-- Name: vendor_ledger_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.vendor_ledger_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: vendor_ledger_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.vendor_ledger_id_seq OWNED BY public.vendor_ledger.id;


--
-- Name: vendor_payment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vendor_payment (
    id integer NOT NULL,
    vendor_id integer,
    payment_date date NOT NULL,
    amount numeric(12,2) NOT NULL,
    payment_mode character varying(50) NOT NULL,
    notes text,
    tenant_id integer DEFAULT 1,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    purchase_invoice_id integer
);


--
-- Name: vendor_payment_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.vendor_payment_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: vendor_payment_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.vendor_payment_id_seq OWNED BY public.vendor_payment.id;


--
-- Name: advance_order id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order ALTER COLUMN id SET DEFAULT nextval('public.advance_order_id_seq'::regclass);


--
-- Name: advance_order_activity_log id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_activity_log ALTER COLUMN id SET DEFAULT nextval('public.advance_order_activity_log_id_seq'::regclass);


--
-- Name: advance_order_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item ALTER COLUMN id SET DEFAULT nextval('public.advance_order_item_id_seq'::regclass);


--
-- Name: advance_order_item_receipt id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt ALTER COLUMN id SET DEFAULT nextval('public.advance_order_item_receipt_id_seq'::regclass);


--
-- Name: app_user id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.app_user ALTER COLUMN id SET DEFAULT nextval('public.app_user_id_seq'::regclass);


--
-- Name: audit_log id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_log ALTER COLUMN id SET DEFAULT nextval('public.audit_log_id_seq'::regclass);


--
-- Name: backup_history id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.backup_history ALTER COLUMN id SET DEFAULT nextval('public.backup_history_id_seq'::regclass);


--
-- Name: bank_reconciliation id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_reconciliation ALTER COLUMN id SET DEFAULT nextval('public.bank_reconciliation_id_seq'::regclass);


--
-- Name: bank_statement_import id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_statement_import ALTER COLUMN id SET DEFAULT nextval('public.bank_statement_import_id_seq'::regclass);


--
-- Name: brand id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.brand ALTER COLUMN id SET DEFAULT nextval('public.brand_id_seq'::regclass);


--
-- Name: business_profile id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.business_profile ALTER COLUMN id SET DEFAULT nextval('public.business_profile_id_seq'::regclass);


--
-- Name: category id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.category ALTER COLUMN id SET DEFAULT nextval('public.category_id_seq'::regclass);


--
-- Name: company_settings id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.company_settings ALTER COLUMN id SET DEFAULT nextval('public.company_settings_id_seq'::regclass);


--
-- Name: cost_centre id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cost_centre ALTER COLUMN id SET DEFAULT nextval('public.cost_centre_id_seq'::regclass);


--
-- Name: customer id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer ALTER COLUMN id SET DEFAULT nextval('public.customer_id_seq'::regclass);


--
-- Name: customer_ledger id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_ledger ALTER COLUMN id SET DEFAULT nextval('public.customer_ledger_id_seq'::regclass);


--
-- Name: customer_payment id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_payment ALTER COLUMN id SET DEFAULT nextval('public.customer_payment_id_seq'::regclass);


--
-- Name: day_closure id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure ALTER COLUMN id SET DEFAULT nextval('public.day_closure_id_seq'::regclass);


--
-- Name: day_closure_stock_snapshot id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_stock_snapshot ALTER COLUMN id SET DEFAULT nextval('public.day_closure_stock_snapshot_id_seq'::regclass);


--
-- Name: day_closure_tax_digest id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_tax_digest ALTER COLUMN id SET DEFAULT nextval('public.day_closure_tax_digest_id_seq'::regclass);


--
-- Name: doctor id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.doctor ALTER COLUMN id SET DEFAULT nextval('public.doctor_id_seq'::regclass);


--
-- Name: drug_schedule id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.drug_schedule ALTER COLUMN id SET DEFAULT nextval('public.drug_schedule_id_seq'::regclass);


--
-- Name: einvoice_audit_log id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.einvoice_audit_log ALTER COLUMN id SET DEFAULT nextval('public.einvoice_audit_log_id_seq'::regclass);


--
-- Name: expiry_return id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.expiry_return ALTER COLUMN id SET DEFAULT nextval('public.expiry_return_id_seq'::regclass);


--
-- Name: financial_year_closure id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure ALTER COLUMN id SET DEFAULT nextval('public.financial_year_closure_id_seq'::regclass);


--
-- Name: financial_year_closure_balance id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_balance ALTER COLUMN id SET DEFAULT nextval('public.financial_year_closure_balance_id_seq'::regclass);


--
-- Name: financial_year_closure_batch id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_batch ALTER COLUMN id SET DEFAULT nextval('public.financial_year_closure_batch_id_seq'::regclass);


--
-- Name: financial_year_closure_gst id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_gst ALTER COLUMN id SET DEFAULT nextval('public.financial_year_closure_gst_id_seq'::regclass);


--
-- Name: financial_year_closure_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_item ALTER COLUMN id SET DEFAULT nextval('public.financial_year_closure_item_id_seq'::regclass);


--
-- Name: generic_content id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.generic_content ALTER COLUMN id SET DEFAULT nextval('public.generic_content_id_seq'::regclass);


--
-- Name: gl_account id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_account ALTER COLUMN id SET DEFAULT nextval('public.gl_account_id_seq'::regclass);


--
-- Name: gl_posting_failure id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_posting_failure ALTER COLUMN id SET DEFAULT nextval('public.gl_posting_failure_id_seq'::regclass);


--
-- Name: gl_voucher id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher ALTER COLUMN id SET DEFAULT nextval('public.gl_voucher_id_seq'::regclass);


--
-- Name: gl_voucher_line id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher_line ALTER COLUMN id SET DEFAULT nextval('public.gl_voucher_line_id_seq'::regclass);


--
-- Name: gst_2b_import id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_2b_import ALTER COLUMN id SET DEFAULT nextval('public.gst_2b_import_id_seq'::regclass);


--
-- Name: gst_audit_trail id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_audit_trail ALTER COLUMN id SET DEFAULT nextval('public.gst_audit_trail_id_seq'::regclass);


--
-- Name: gst_correction_action id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_correction_action ALTER COLUMN id SET DEFAULT nextval('public.gst_correction_action_id_seq'::regclass);


--
-- Name: gst_filed_return id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filed_return ALTER COLUMN id SET DEFAULT nextval('public.gst_filed_return_id_seq'::regclass);


--
-- Name: gst_filing_period id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filing_period ALTER COLUMN id SET DEFAULT nextval('public.gst_filing_period_id_seq'::regclass);


--
-- Name: gst_filing_snapshot id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filing_snapshot ALTER COLUMN id SET DEFAULT nextval('public.gst_filing_snapshot_id_seq'::regclass);


--
-- Name: gst_gstr1_manual_row id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_gstr1_manual_row ALTER COLUMN id SET DEFAULT nextval('public.gst_gstr1_manual_row_id_seq'::regclass);


--
-- Name: gst_portal_import_batch id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_portal_import_batch ALTER COLUMN id SET DEFAULT nextval('public.gst_portal_import_batch_id_seq'::regclass);


--
-- Name: gst_portal_purchase_doc id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_portal_purchase_doc ALTER COLUMN id SET DEFAULT nextval('public.gst_portal_purchase_doc_id_seq'::regclass);


--
-- Name: gst_reconciliation_action id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_action ALTER COLUMN id SET DEFAULT nextval('public.gst_reconciliation_action_id_seq'::regclass);


--
-- Name: gst_reconciliation_result id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_result ALTER COLUMN id SET DEFAULT nextval('public.gst_reconciliation_result_id_seq'::regclass);


--
-- Name: gst_return_snapshot id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_return_snapshot ALTER COLUMN id SET DEFAULT nextval('public.gst_return_snapshot_id_seq'::regclass);


--
-- Name: gst_upload_log id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_upload_log ALTER COLUMN id SET DEFAULT nextval('public.gst_upload_log_id_seq'::regclass);


--
-- Name: gst_validation_issue id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_validation_issue ALTER COLUMN id SET DEFAULT nextval('public.gst_validation_issue_id_seq'::regclass);


--
-- Name: gstr1_materialized_cache id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gstr1_materialized_cache ALTER COLUMN id SET DEFAULT nextval('public.gstr1_materialized_cache_id_seq'::regclass);


--
-- Name: h1_dispensing_register id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.h1_dispensing_register ALTER COLUMN id SET DEFAULT nextval('public.h1_dispensing_register_id_seq'::regclass);


--
-- Name: held_sale id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale ALTER COLUMN id SET DEFAULT nextval('public.held_sale_id_seq'::regclass);


--
-- Name: held_sale_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_item ALTER COLUMN id SET DEFAULT nextval('public.held_sale_item_id_seq'::regclass);


--
-- Name: held_sale_payment id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_payment ALTER COLUMN id SET DEFAULT nextval('public.held_sale_payment_id_seq'::regclass);


--
-- Name: inventory_ledger id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger ALTER COLUMN id SET DEFAULT nextval('public.inventory_ledger_id_seq'::regclass);


--
-- Name: invoice_counter id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice_counter ALTER COLUMN id SET DEFAULT nextval('public.invoice_counter_id_seq'::regclass);


--
-- Name: item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item ALTER COLUMN id SET DEFAULT nextval('public.item_id_seq'::regclass);


--
-- Name: item_batch id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_batch ALTER COLUMN id SET DEFAULT nextval('public.item_batch_id_seq'::regclass);


--
-- Name: item_group id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_group ALTER COLUMN id SET DEFAULT nextval('public.item_group_id_seq'::regclass);


--
-- Name: item_variant id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_variant ALTER COLUMN id SET DEFAULT nextval('public.item_variant_id_seq'::regclass);


--
-- Name: license_info id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.license_info ALTER COLUMN id SET DEFAULT nextval('public.license_info_id_seq'::regclass);


--
-- Name: manufacturer id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.manufacturer ALTER COLUMN id SET DEFAULT nextval('public.manufacturer_id_seq'::regclass);


--
-- Name: narcotics_register id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.narcotics_register ALTER COLUMN id SET DEFAULT nextval('public.narcotics_register_id_seq'::regclass);


--
-- Name: purchase_invoice id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_invoice ALTER COLUMN id SET DEFAULT nextval('public.purchase_invoice_id_seq'::regclass);


--
-- Name: purchase_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_item ALTER COLUMN id SET DEFAULT nextval('public.purchase_item_id_seq'::regclass);


--
-- Name: purchase_return id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return ALTER COLUMN id SET DEFAULT nextval('public.purchase_return_id_seq'::regclass);


--
-- Name: purchase_return_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return_item ALTER COLUMN id SET DEFAULT nextval('public.purchase_return_item_id_seq'::regclass);


--
-- Name: rack id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rack ALTER COLUMN id SET DEFAULT nextval('public.rack_id_seq'::regclass);


--
-- Name: role id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role ALTER COLUMN id SET DEFAULT nextval('public.role_id_seq'::regclass);


--
-- Name: sales_invoice id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice ALTER COLUMN id SET DEFAULT nextval('public.sales_invoice_id_seq'::regclass);


--
-- Name: sales_invoice_payment id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice_payment ALTER COLUMN id SET DEFAULT nextval('public.sales_invoice_payment_id_seq'::regclass);


--
-- Name: sales_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_item ALTER COLUMN id SET DEFAULT nextval('public.sales_item_id_seq'::regclass);


--
-- Name: sales_return id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return ALTER COLUMN id SET DEFAULT nextval('public.sales_return_id_seq'::regclass);


--
-- Name: sales_return_item id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return_item ALTER COLUMN id SET DEFAULT nextval('public.sales_return_item_id_seq'::regclass);


--
-- Name: shortage id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shortage ALTER COLUMN id SET DEFAULT nextval('public.shortage_id_seq'::regclass);


--
-- Name: stock_adjustment_log id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_adjustment_log ALTER COLUMN id SET DEFAULT nextval('public.stock_adjustment_log_id_seq'::regclass);


--
-- Name: tax id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tax ALTER COLUMN id SET DEFAULT nextval('public.tax_id_seq'::regclass);


--
-- Name: unit id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.unit ALTER COLUMN id SET DEFAULT nextval('public.unit_id_seq'::regclass);


--
-- Name: vendor id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor ALTER COLUMN id SET DEFAULT nextval('public.vendor_id_seq'::regclass);


--
-- Name: vendor_ledger id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_ledger ALTER COLUMN id SET DEFAULT nextval('public.vendor_ledger_id_seq'::regclass);


--
-- Name: vendor_payment id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_payment ALTER COLUMN id SET DEFAULT nextval('public.vendor_payment_id_seq'::regclass);


--
-- Name: advance_order_activity_log advance_order_activity_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_activity_log
    ADD CONSTRAINT advance_order_activity_log_pkey PRIMARY KEY (id);


--
-- Name: advance_order_item advance_order_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item
    ADD CONSTRAINT advance_order_item_pkey PRIMARY KEY (id);


--
-- Name: advance_order_item_receipt advance_order_item_receipt_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_pkey PRIMARY KEY (id);


--
-- Name: advance_order advance_order_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order
    ADD CONSTRAINT advance_order_pkey PRIMARY KEY (id);


--
-- Name: app_user app_user_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.app_user
    ADD CONSTRAINT app_user_pkey PRIMARY KEY (id);


--
-- Name: audit_log_archive audit_log_archive_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_log_archive
    ADD CONSTRAINT audit_log_archive_pkey PRIMARY KEY (id);


--
-- Name: audit_log audit_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_log
    ADD CONSTRAINT audit_log_pkey PRIMARY KEY (id);


--
-- Name: backup_history backup_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.backup_history
    ADD CONSTRAINT backup_history_pkey PRIMARY KEY (id);


--
-- Name: bank_reconciliation bank_reconciliation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_reconciliation
    ADD CONSTRAINT bank_reconciliation_pkey PRIMARY KEY (id);


--
-- Name: bank_statement_import bank_statement_import_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_statement_import
    ADD CONSTRAINT bank_statement_import_pkey PRIMARY KEY (id);


--
-- Name: brand brand_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.brand
    ADD CONSTRAINT brand_pkey PRIMARY KEY (id);


--
-- Name: business_profile business_profile_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.business_profile
    ADD CONSTRAINT business_profile_pkey PRIMARY KEY (id);


--
-- Name: category category_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.category
    ADD CONSTRAINT category_pkey PRIMARY KEY (id);


--
-- Name: company_settings company_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.company_settings
    ADD CONSTRAINT company_settings_pkey PRIMARY KEY (id);


--
-- Name: cost_centre cost_centre_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cost_centre
    ADD CONSTRAINT cost_centre_pkey PRIMARY KEY (id);


--
-- Name: customer_ledger customer_ledger_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_pkey PRIMARY KEY (id);


--
-- Name: customer_payment customer_payment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_payment
    ADD CONSTRAINT customer_payment_pkey PRIMARY KEY (id);


--
-- Name: customer customer_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer
    ADD CONSTRAINT customer_pkey PRIMARY KEY (id);


--
-- Name: day_closure day_closure_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure
    ADD CONSTRAINT day_closure_pkey PRIMARY KEY (id);


--
-- Name: day_closure_stock_snapshot day_closure_stock_snapshot_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_stock_snapshot
    ADD CONSTRAINT day_closure_stock_snapshot_pkey PRIMARY KEY (id);


--
-- Name: day_closure_tax_digest day_closure_tax_digest_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_tax_digest
    ADD CONSTRAINT day_closure_tax_digest_pkey PRIMARY KEY (id);


--
-- Name: doctor doctor_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.doctor
    ADD CONSTRAINT doctor_pkey PRIMARY KEY (id);


--
-- Name: drug_schedule drug_schedule_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.drug_schedule
    ADD CONSTRAINT drug_schedule_pkey PRIMARY KEY (id);


--
-- Name: einvoice_audit_log einvoice_audit_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.einvoice_audit_log
    ADD CONSTRAINT einvoice_audit_log_pkey PRIMARY KEY (id);


--
-- Name: expiry_return expiry_return_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.expiry_return
    ADD CONSTRAINT expiry_return_pkey PRIMARY KEY (id);


--
-- Name: financial_year_closure_balance financial_year_closure_balance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_balance
    ADD CONSTRAINT financial_year_closure_balance_pkey PRIMARY KEY (id);


--
-- Name: financial_year_closure_batch financial_year_closure_batch_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_batch
    ADD CONSTRAINT financial_year_closure_batch_pkey PRIMARY KEY (id);


--
-- Name: financial_year_closure financial_year_closure_closure_date_tenant_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure
    ADD CONSTRAINT financial_year_closure_closure_date_tenant_id_key UNIQUE (closure_date, tenant_id);


--
-- Name: financial_year_closure_gst financial_year_closure_gst_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_gst
    ADD CONSTRAINT financial_year_closure_gst_pkey PRIMARY KEY (id);


--
-- Name: financial_year_closure_item financial_year_closure_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_item
    ADD CONSTRAINT financial_year_closure_item_pkey PRIMARY KEY (id);


--
-- Name: financial_year_closure financial_year_closure_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure
    ADD CONSTRAINT financial_year_closure_pkey PRIMARY KEY (id);


--
-- Name: generic_content generic_content_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.generic_content
    ADD CONSTRAINT generic_content_pkey PRIMARY KEY (id);


--
-- Name: gl_account gl_account_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_account
    ADD CONSTRAINT gl_account_pkey PRIMARY KEY (id);


--
-- Name: gl_posting_failure gl_posting_failure_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_posting_failure
    ADD CONSTRAINT gl_posting_failure_pkey PRIMARY KEY (id);


--
-- Name: gl_voucher_line gl_voucher_line_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher_line
    ADD CONSTRAINT gl_voucher_line_pkey PRIMARY KEY (id);


--
-- Name: gl_voucher gl_voucher_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher
    ADD CONSTRAINT gl_voucher_pkey PRIMARY KEY (id);


--
-- Name: gst_2b_import gst_2b_import_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_2b_import
    ADD CONSTRAINT gst_2b_import_pkey PRIMARY KEY (id);


--
-- Name: gst_audit_trail gst_audit_trail_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_audit_trail
    ADD CONSTRAINT gst_audit_trail_pkey PRIMARY KEY (id);


--
-- Name: gst_correction_action gst_correction_action_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_correction_action
    ADD CONSTRAINT gst_correction_action_pkey PRIMARY KEY (id);


--
-- Name: gst_filed_return gst_filed_return_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filed_return
    ADD CONSTRAINT gst_filed_return_pkey PRIMARY KEY (id);


--
-- Name: gst_filing_period gst_filing_period_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filing_period
    ADD CONSTRAINT gst_filing_period_pkey PRIMARY KEY (id);


--
-- Name: gst_filing_snapshot gst_filing_snapshot_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filing_snapshot
    ADD CONSTRAINT gst_filing_snapshot_pkey PRIMARY KEY (id);


--
-- Name: gst_gstr1_manual_row gst_gstr1_manual_row_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_gstr1_manual_row
    ADD CONSTRAINT gst_gstr1_manual_row_pkey PRIMARY KEY (id);


--
-- Name: gst_portal_import_batch gst_portal_import_batch_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_portal_import_batch
    ADD CONSTRAINT gst_portal_import_batch_pkey PRIMARY KEY (id);


--
-- Name: gst_portal_purchase_doc gst_portal_purchase_doc_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_portal_purchase_doc
    ADD CONSTRAINT gst_portal_purchase_doc_pkey PRIMARY KEY (id);


--
-- Name: gst_reconciliation_action gst_reconciliation_action_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_action
    ADD CONSTRAINT gst_reconciliation_action_pkey PRIMARY KEY (id);


--
-- Name: gst_reconciliation_result gst_reconciliation_result_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_result
    ADD CONSTRAINT gst_reconciliation_result_pkey PRIMARY KEY (id);


--
-- Name: gst_return_snapshot gst_return_snapshot_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_return_snapshot
    ADD CONSTRAINT gst_return_snapshot_pkey PRIMARY KEY (id);


--
-- Name: gst_upload_log gst_upload_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_upload_log
    ADD CONSTRAINT gst_upload_log_pkey PRIMARY KEY (id);


--
-- Name: gst_validation_issue gst_validation_issue_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_validation_issue
    ADD CONSTRAINT gst_validation_issue_pkey PRIMARY KEY (id);


--
-- Name: gstr1_materialized_cache gstr1_materialized_cache_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gstr1_materialized_cache
    ADD CONSTRAINT gstr1_materialized_cache_pkey PRIMARY KEY (id);


--
-- Name: h1_dispensing_register h1_dispensing_register_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.h1_dispensing_register
    ADD CONSTRAINT h1_dispensing_register_pkey PRIMARY KEY (id);


--
-- Name: held_sale held_sale_hold_no_tenant_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale
    ADD CONSTRAINT held_sale_hold_no_tenant_id_key UNIQUE (hold_no, tenant_id);


--
-- Name: held_sale_item held_sale_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_item
    ADD CONSTRAINT held_sale_item_pkey PRIMARY KEY (id);


--
-- Name: held_sale_payment held_sale_payment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_payment
    ADD CONSTRAINT held_sale_payment_pkey PRIMARY KEY (id);


--
-- Name: held_sale held_sale_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale
    ADD CONSTRAINT held_sale_pkey PRIMARY KEY (id);


--
-- Name: inventory_ledger_archive inventory_ledger_archive_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger_archive
    ADD CONSTRAINT inventory_ledger_archive_pkey PRIMARY KEY (id);


--
-- Name: inventory_ledger inventory_ledger_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger
    ADD CONSTRAINT inventory_ledger_pkey PRIMARY KEY (id);


--
-- Name: invoice_counter invoice_counter_counter_type_financial_year_tenant_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice_counter
    ADD CONSTRAINT invoice_counter_counter_type_financial_year_tenant_id_key UNIQUE (counter_type, financial_year, tenant_id);


--
-- Name: invoice_counter invoice_counter_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice_counter
    ADD CONSTRAINT invoice_counter_pkey PRIMARY KEY (id);


--
-- Name: item_analytics item_analytics_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_analytics
    ADD CONSTRAINT item_analytics_pkey PRIMARY KEY (item_id);


--
-- Name: item_batch item_batch_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_batch
    ADD CONSTRAINT item_batch_pkey PRIMARY KEY (id);


--
-- Name: item_group item_group_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_group
    ADD CONSTRAINT item_group_pkey PRIMARY KEY (id);


--
-- Name: item item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_pkey PRIMARY KEY (id);


--
-- Name: item_variant item_variant_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_variant
    ADD CONSTRAINT item_variant_pkey PRIMARY KEY (id);


--
-- Name: license_info license_info_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.license_info
    ADD CONSTRAINT license_info_pkey PRIMARY KEY (id);


--
-- Name: manufacturer manufacturer_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.manufacturer
    ADD CONSTRAINT manufacturer_pkey PRIMARY KEY (id);


--
-- Name: narcotics_register narcotics_register_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.narcotics_register
    ADD CONSTRAINT narcotics_register_pkey PRIMARY KEY (id);


--
-- Name: purchase_invoice purchase_invoice_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_invoice
    ADD CONSTRAINT purchase_invoice_pkey PRIMARY KEY (id);


--
-- Name: purchase_item purchase_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_item
    ADD CONSTRAINT purchase_item_pkey PRIMARY KEY (id);


--
-- Name: purchase_return_item purchase_return_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return_item
    ADD CONSTRAINT purchase_return_item_pkey PRIMARY KEY (id);


--
-- Name: purchase_return purchase_return_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return
    ADD CONSTRAINT purchase_return_pkey PRIMARY KEY (id);


--
-- Name: rack rack_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rack
    ADD CONSTRAINT rack_pkey PRIMARY KEY (id);


--
-- Name: role role_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role
    ADD CONSTRAINT role_pkey PRIMARY KEY (id);


--
-- Name: sales_invoice_payment sales_invoice_payment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice_payment
    ADD CONSTRAINT sales_invoice_payment_pkey PRIMARY KEY (id);


--
-- Name: sales_invoice sales_invoice_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice
    ADD CONSTRAINT sales_invoice_pkey PRIMARY KEY (id);


--
-- Name: sales_item sales_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_item
    ADD CONSTRAINT sales_item_pkey PRIMARY KEY (id);


--
-- Name: sales_return_item sales_return_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return_item
    ADD CONSTRAINT sales_return_item_pkey PRIMARY KEY (id);


--
-- Name: sales_return sales_return_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return
    ADD CONSTRAINT sales_return_pkey PRIMARY KEY (id);


--
-- Name: shortage shortage_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shortage
    ADD CONSTRAINT shortage_pkey PRIMARY KEY (id);


--
-- Name: stock_adjustment_log stock_adjustment_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_adjustment_log
    ADD CONSTRAINT stock_adjustment_log_pkey PRIMARY KEY (id);


--
-- Name: tax tax_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tax
    ADD CONSTRAINT tax_pkey PRIMARY KEY (id);


--
-- Name: unit unit_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.unit
    ADD CONSTRAINT unit_pkey PRIMARY KEY (id);


--
-- Name: cost_centre uq_cost_centre_tenant_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cost_centre
    ADD CONSTRAINT uq_cost_centre_tenant_code UNIQUE (tenant_id, code);


--
-- Name: gl_account uq_gl_account_tenant_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_account
    ADD CONSTRAINT uq_gl_account_tenant_code UNIQUE (tenant_id, code);


--
-- Name: gl_voucher uq_gl_voucher_source; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher
    ADD CONSTRAINT uq_gl_voucher_source UNIQUE (tenant_id, source_module, source_id);


--
-- Name: gst_filing_period uq_gst_filing_period_tenant_period; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filing_period
    ADD CONSTRAINT uq_gst_filing_period_tenant_period UNIQUE (tenant_id, tax_period);


--
-- Name: vendor_ledger vendor_ledger_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_ledger
    ADD CONSTRAINT vendor_ledger_pkey PRIMARY KEY (id);


--
-- Name: vendor_payment vendor_payment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_payment
    ADD CONSTRAINT vendor_payment_pkey PRIMARY KEY (id);


--
-- Name: vendor vendor_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor
    ADD CONSTRAINT vendor_pkey PRIMARY KEY (id);


--
-- Name: idx_advance_order_fulfillment_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_fulfillment_lookup ON public.advance_order_item USING btree (tenant_id, advance_order_id, item_id);


--
-- Name: idx_advance_order_item_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_item_order ON public.advance_order_item USING btree (advance_order_id);


--
-- Name: idx_advance_order_item_tenant_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_item_tenant_item ON public.advance_order_item USING btree (tenant_id, item_id);


--
-- Name: idx_advance_order_log_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_log_order ON public.advance_order_activity_log USING btree (advance_order_id);


--
-- Name: idx_advance_order_log_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_log_tenant ON public.advance_order_activity_log USING btree (tenant_id, created_at DESC);


--
-- Name: idx_advance_order_name_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_name_trgm ON public.advance_order USING gin (customer_name public.gin_trgm_ops);


--
-- Name: idx_advance_order_receipt_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_receipt_invoice ON public.advance_order_item_receipt USING btree (purchase_invoice_id);


--
-- Name: idx_advance_order_receipt_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_receipt_item ON public.advance_order_item_receipt USING btree (advance_order_item_id);


--
-- Name: idx_advance_order_receipt_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_receipt_order ON public.advance_order_item_receipt USING btree (advance_order_id);


--
-- Name: idx_advance_order_receipt_tenant_received; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_receipt_tenant_received ON public.advance_order_item_receipt USING btree (tenant_id, received_at DESC);


--
-- Name: idx_advance_order_tenant_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_tenant_created ON public.advance_order USING btree (tenant_id, created_at DESC);


--
-- Name: idx_advance_order_tenant_customer; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_tenant_customer ON public.advance_order USING btree (tenant_id, customer_id);


--
-- Name: idx_advance_order_tenant_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_advance_order_tenant_status ON public.advance_order USING btree (tenant_id, status);


--
-- Name: idx_app_user_password_changed; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_app_user_password_changed ON public.app_user USING btree (tenant_id, password_changed_at);


--
-- Name: idx_app_user_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_app_user_tenant ON public.app_user USING btree (tenant_id);


--
-- Name: idx_app_user_tenant_role; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_app_user_tenant_role ON public.app_user USING btree (tenant_id, role_id);


--
-- Name: idx_app_user_tenant_username; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_app_user_tenant_username ON public.app_user USING btree (tenant_id, username);


--
-- Name: idx_audit_log_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_log_date ON public.audit_log USING btree (created_at);


--
-- Name: idx_audit_log_record_table; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_log_record_table ON public.audit_log USING btree (table_name, record_id, tenant_id);


--
-- Name: idx_audit_log_table; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_log_table ON public.audit_log USING btree (table_name);


--
-- Name: idx_audit_log_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_log_tenant ON public.audit_log USING btree (tenant_id);


--
-- Name: idx_audit_log_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_log_user ON public.audit_log USING btree (user_id);


--
-- Name: idx_bank_reconciliation_match; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_bank_reconciliation_match ON public.bank_reconciliation USING btree (tenant_id, match_status);


--
-- Name: idx_bank_reconciliation_statement; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_bank_reconciliation_statement ON public.bank_reconciliation USING btree (statement_id);


--
-- Name: idx_brand_name_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_brand_name_trgm ON public.brand USING gin (lower((name)::text) public.gin_trgm_ops);


--
-- Name: idx_cost_centre_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cost_centre_tenant ON public.cost_centre USING btree (tenant_id);


--
-- Name: idx_customer_email_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_email_trgm ON public.customer USING gin (email public.gin_trgm_ops);


--
-- Name: idx_customer_ledger_customer; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_ledger_customer ON public.customer_ledger USING btree (customer_id);


--
-- Name: idx_customer_ledger_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_ledger_date ON public.customer_ledger USING btree (transaction_date);


--
-- Name: idx_customer_ledger_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_ledger_tenant ON public.customer_ledger USING btree (tenant_id);


--
-- Name: idx_customer_name_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_name_trgm ON public.customer USING gin (name public.gin_trgm_ops);


--
-- Name: idx_customer_payment_tenant_customer_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_payment_tenant_customer_date ON public.customer_payment USING btree (tenant_id, customer_id, payment_date DESC);


--
-- Name: idx_customer_payment_tenant_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_payment_tenant_invoice ON public.customer_payment USING btree (tenant_id, sales_invoice_id);


--
-- Name: idx_customer_phone_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_phone_trgm ON public.customer USING gin (phone public.gin_trgm_ops);


--
-- Name: idx_customer_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_tenant ON public.customer USING btree (tenant_id);


--
-- Name: idx_customer_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_customer_tenant_name ON public.customer USING btree (tenant_id, name);


--
-- Name: idx_day_closure_tenant_open_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_day_closure_tenant_open_date ON public.day_closure USING btree (tenant_id, closure_date) WHERE ((status)::text = 'OPEN'::text);


--
-- Name: idx_dc_stock_snapshot_closure; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dc_stock_snapshot_closure ON public.day_closure_stock_snapshot USING btree (closure_id);


--
-- Name: idx_dc_stock_snapshot_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dc_stock_snapshot_tenant ON public.day_closure_stock_snapshot USING btree (tenant_id);


--
-- Name: idx_dc_tax_digest_closure; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dc_tax_digest_closure ON public.day_closure_tax_digest USING btree (closure_id);


--
-- Name: idx_dc_terminal; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dc_terminal ON public.day_closure USING btree (terminal_id);


--
-- Name: idx_doctor_tenant_name_lower; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_doctor_tenant_name_lower ON public.doctor USING btree (tenant_id, lower((name)::text));


--
-- Name: idx_einvoice_audit_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_einvoice_audit_invoice ON public.einvoice_audit_log USING btree (invoice_id);


--
-- Name: idx_einvoice_audit_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_einvoice_audit_tenant ON public.einvoice_audit_log USING btree (tenant_id);


--
-- Name: idx_financial_year_closure_item_closure; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_financial_year_closure_item_closure ON public.financial_year_closure_item USING btree (closure_id);


--
-- Name: idx_financial_year_closure_item_tenant_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_financial_year_closure_item_tenant_item ON public.financial_year_closure_item USING btree (tenant_id, item_id);


--
-- Name: idx_financial_year_closure_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_financial_year_closure_tenant_date ON public.financial_year_closure USING btree (tenant_id, closure_date DESC);


--
-- Name: idx_fyc_balance_closure; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_fyc_balance_closure ON public.financial_year_closure_balance USING btree (closure_id);


--
-- Name: idx_fyc_balance_entity; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_fyc_balance_entity ON public.financial_year_closure_balance USING btree (closure_id, entity_type);


--
-- Name: idx_fyc_batch_closure; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_fyc_batch_closure ON public.financial_year_closure_batch USING btree (closure_id);


--
-- Name: idx_fyc_batch_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_fyc_batch_tenant ON public.financial_year_closure_batch USING btree (tenant_id, item_id);


--
-- Name: idx_fyc_gst_closure; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_fyc_gst_closure ON public.financial_year_closure_gst USING btree (closure_id);


--
-- Name: idx_gl_account_tenant_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gl_account_tenant_type ON public.gl_account USING btree (tenant_id, account_type);


--
-- Name: idx_gl_posting_failure_unresolved; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gl_posting_failure_unresolved ON public.gl_posting_failure USING btree (tenant_id, resolved, created_at DESC) WHERE (resolved = false);


--
-- Name: idx_gl_voucher_line_account; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gl_voucher_line_account ON public.gl_voucher_line USING btree (tenant_id, account_id);


--
-- Name: idx_gl_voucher_line_voucher; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gl_voucher_line_voucher ON public.gl_voucher_line USING btree (voucher_id);


--
-- Name: idx_gl_voucher_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gl_voucher_tenant_date ON public.gl_voucher USING btree (tenant_id, voucher_date DESC);


--
-- Name: idx_gst_2b_import_inv_supp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_2b_import_inv_supp ON public.gst_2b_import USING btree (invoice_no, supplier_gstin);


--
-- Name: idx_gst_2b_import_tenant_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_2b_import_tenant_period ON public.gst_2b_import USING btree (tenant_id, invoice_date);


--
-- Name: idx_gst_audit_tenant_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_audit_tenant_period ON public.gst_audit_trail USING btree (tenant_id, tax_period);


--
-- Name: idx_gst_filed_return_tenant_period_type_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_filed_return_tenant_period_type_created ON public.gst_filed_return USING btree (tenant_id, tax_period, return_type, created_at DESC);


--
-- Name: idx_gst_filing_period_tenant_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_filing_period_tenant_period ON public.gst_filing_period USING btree (tenant_id, tax_period);


--
-- Name: idx_gst_filing_snapshot_tenant_period_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_filing_snapshot_tenant_period_type ON public.gst_filing_snapshot USING btree (tenant_id, tax_period, snapshot_type, created_at DESC);


--
-- Name: idx_gst_gstr1_manual_row_tenant_period_section_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_gstr1_manual_row_tenant_period_section_created ON public.gst_gstr1_manual_row USING btree (tenant_id, tax_period, section, created_at DESC);


--
-- Name: idx_gst_issue_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_issue_invoice ON public.gst_validation_issue USING btree (invoice_id, invoice_type);


--
-- Name: idx_gst_issue_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_issue_period ON public.gst_validation_issue USING btree (tax_period, tenant_id);


--
-- Name: idx_gst_portal_import_batch_tenant_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_portal_import_batch_tenant_period ON public.gst_portal_import_batch USING btree (tenant_id, tax_period, import_type, started_at DESC);


--
-- Name: idx_gst_portal_purchase_doc_match_key; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_portal_purchase_doc_match_key ON public.gst_portal_purchase_doc USING btree (tenant_id, tax_period, supplier_gstin, document_number);


--
-- Name: idx_gst_portal_purchase_doc_tenant_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_portal_purchase_doc_tenant_period ON public.gst_portal_purchase_doc USING btree (tenant_id, tax_period, source_type);


--
-- Name: idx_gst_recon_purchase_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_recon_purchase_id ON public.gst_reconciliation_result USING btree (purchase_invoice_id);


--
-- Name: idx_gst_reconciliation_action_tenant_result; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_reconciliation_action_tenant_result ON public.gst_reconciliation_action USING btree (tenant_id, reconciliation_result_id, created_at DESC);


--
-- Name: idx_gst_reconciliation_result_tenant_period_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_reconciliation_result_tenant_period_type ON public.gst_reconciliation_result USING btree (tenant_id, tax_period, recon_type);


--
-- Name: idx_gst_upload_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gst_upload_period ON public.gst_upload_log USING btree (period, tenant_id);


--
-- Name: idx_gstr1_cache_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_gstr1_cache_lookup ON public.gstr1_materialized_cache USING btree (tenant_id, period_start, period_end);


--
-- Name: idx_h1_register_tenant_date_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_h1_register_tenant_date_status ON public.h1_dispensing_register USING btree (tenant_id, dispensed_at DESC, record_status);


--
-- Name: idx_h1_register_tenant_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_h1_register_tenant_invoice ON public.h1_dispensing_register USING btree (tenant_id, sale_invoice_id);


--
-- Name: idx_held_sale_item_sale; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_held_sale_item_sale ON public.held_sale_item USING btree (held_sale_id);


--
-- Name: idx_held_sale_payment_sale; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_held_sale_payment_sale ON public.held_sale_payment USING btree (held_sale_id, tenant_id, line_no);


--
-- Name: idx_held_sale_tenant_held_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_held_sale_tenant_held_at ON public.held_sale USING btree (tenant_id, held_at DESC);


--
-- Name: idx_inv_ledger_pit; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_inv_ledger_pit ON public.inventory_ledger USING btree (item_id, batch_id, created_at);


--
-- Name: idx_inventory_ledger_item_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_inventory_ledger_item_date ON public.inventory_ledger USING btree (item_id, created_at, tenant_id);


--
-- Name: idx_inventory_ledger_tenant_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_inventory_ledger_tenant_batch ON public.inventory_ledger USING btree (tenant_id, batch_id, created_at);


--
-- Name: idx_item_active_tenant_barcode; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_active_tenant_barcode ON public.item USING btree (tenant_id, barcode) WHERE (is_active = true);


--
-- Name: idx_item_active_tenant_barcode_prefix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_active_tenant_barcode_prefix ON public.item USING btree (tenant_id, lower((barcode)::text) text_pattern_ops) WHERE ((is_active = true) AND (barcode IS NOT NULL) AND ((barcode)::text <> ''::text));


--
-- Name: idx_item_active_tenant_generic_prefix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_active_tenant_generic_prefix ON public.item USING btree (tenant_id, lower((generic_name)::text) text_pattern_ops) WHERE ((is_active = true) AND (generic_name IS NOT NULL));


--
-- Name: idx_item_active_tenant_name_prefix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_active_tenant_name_prefix ON public.item USING btree (tenant_id, lower((name)::text) text_pattern_ops) WHERE (is_active = true);


--
-- Name: idx_item_analytics_risk; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_analytics_risk ON public.item_analytics USING btree (tenant_id, inventory_risk);


--
-- Name: idx_item_analytics_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_analytics_tenant ON public.item_analytics USING btree (tenant_id);


--
-- Name: idx_item_barcode; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_barcode ON public.item USING btree (barcode);


--
-- Name: idx_item_barcode_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_barcode_tenant ON public.item USING btree (barcode, tenant_id);


--
-- Name: idx_item_barcode_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_barcode_trgm ON public.item USING gin (lower((barcode)::text) public.gin_trgm_ops);


--
-- Name: idx_item_batch_batch_no_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_batch_batch_no_trgm ON public.item_batch USING gin (batch_no public.gin_trgm_ops);


--
-- Name: idx_item_batch_positive_tenant_item_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_batch_positive_tenant_item_expiry ON public.item_batch USING btree (tenant_id, item_id, expiry_date) WHERE (quantity > 0);


--
-- Name: idx_item_batch_tenant_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_batch_tenant_expiry ON public.item_batch USING btree (tenant_id, expiry_date);


--
-- Name: idx_item_batch_tenant_vendor_item_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_batch_tenant_vendor_item_expiry ON public.item_batch USING btree (tenant_id, vendor_id, item_id, expiry_date);


--
-- Name: idx_item_generic; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_generic ON public.item USING btree (generic_name);


--
-- Name: idx_item_generic_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_generic_trgm ON public.item USING gin (lower((generic_name)::text) public.gin_trgm_ops);


--
-- Name: idx_item_intelligence_cold_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_intelligence_cold_order ON public.item USING btree (tenant_id, (
CASE
    WHEN (COALESCE(current_stock, 0) <= 0) THEN 0
    WHEN ((COALESCE(current_stock, 0) <= COALESCE(reorder_level, 0)) AND (COALESCE(reorder_level, 0) > 0)) THEN 2
    ELSE 4
END), name) INCLUDE (id, current_stock, reorder_level) WHERE (is_active = true);


--
-- Name: idx_item_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_name ON public.item USING btree (name);


--
-- Name: idx_item_name_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_name_trgm ON public.item USING gin (lower((name)::text) public.gin_trgm_ops);


--
-- Name: idx_item_search_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_search_trgm ON public.item USING gin (name public.gin_trgm_ops, generic_name public.gin_trgm_ops);


--
-- Name: idx_item_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_tenant ON public.item USING btree (tenant_id);


--
-- Name: idx_item_tenant_active; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_tenant_active ON public.item USING btree (tenant_id, is_active);


--
-- Name: idx_item_variant_barcode; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_variant_barcode ON public.item_variant USING btree (tenant_id, barcode) WHERE ((barcode IS NOT NULL) AND ((barcode)::text <> ''::text));


--
-- Name: idx_item_variant_tenant_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_item_variant_tenant_item ON public.item_variant USING btree (tenant_id, item_id);


--
-- Name: idx_manufacturer_name_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_manufacturer_name_trgm ON public.manufacturer USING gin (lower((name)::text) public.gin_trgm_ops);


--
-- Name: idx_narcotics_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_narcotics_date ON public.narcotics_register USING btree (dispensed_at);


--
-- Name: idx_narcotics_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_narcotics_item ON public.narcotics_register USING btree (item_id);


--
-- Name: idx_narcotics_tenant_date_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_narcotics_tenant_date_status ON public.narcotics_register USING btree (tenant_id, dispensed_at DESC, record_status);


--
-- Name: idx_portal_doc_normalized_key; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_portal_doc_normalized_key ON public.gst_portal_purchase_doc USING btree (tenant_id, COALESCE(NULLIF(regexp_replace(regexp_replace(upper(TRIM(BOTH FROM document_number)), '[^A-Z0-9]'::text, ''::text, 'g'::text), '^0+'::text, ''::text), ''::text), 'NO_SUPPLIER_INV'::text));


--
-- Name: idx_purchase_inv_normalized_key; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_inv_normalized_key ON public.purchase_invoice USING btree (tenant_id, COALESCE(NULLIF(regexp_replace(regexp_replace(upper(TRIM(BOTH FROM COALESCE(vendor_invoice_no, invoice_no))), '[^A-Z0-9]'::text, ''::text, 'g'::text), '^0+'::text, ''::text), ''::text), 'NO_VENDOR_INV'::text));


--
-- Name: idx_purchase_invoice_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_date ON public.purchase_invoice USING btree (invoice_date);


--
-- Name: idx_purchase_invoice_date_covering; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_date_covering ON public.purchase_invoice USING btree (tenant_id, invoice_date DESC, id);


--
-- Name: idx_purchase_invoice_gst_applicable; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_gst_applicable ON public.purchase_invoice USING btree (tenant_id, gst_applicable);


--
-- Name: idx_purchase_invoice_invoice_no_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_invoice_no_trgm ON public.purchase_invoice USING gin (lower((invoice_no)::text) public.gin_trgm_ops);


--
-- Name: idx_purchase_invoice_itc_eligible; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_itc_eligible ON public.purchase_invoice USING btree (tenant_id, itc_eligible);


--
-- Name: idx_purchase_invoice_pending_vendor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_pending_vendor ON public.purchase_invoice USING btree (tenant_id, vendor_id, invoice_date) WHERE (balance_amount > (0)::numeric);


--
-- Name: idx_purchase_invoice_rcm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_rcm ON public.purchase_invoice USING btree (tenant_id, rcm_applicable);


--
-- Name: idx_purchase_invoice_supplier_gstin; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_supplier_gstin ON public.purchase_invoice USING btree (supplier_gstin);


--
-- Name: idx_purchase_invoice_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_tenant ON public.purchase_invoice USING btree (tenant_id);


--
-- Name: idx_purchase_invoice_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_tenant_date ON public.purchase_invoice USING btree (tenant_id, invoice_date DESC);


--
-- Name: idx_purchase_invoice_tenant_filing_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_tenant_filing_period ON public.purchase_invoice USING btree (tenant_id, filing_period);


--
-- Name: idx_purchase_invoice_tenant_invoice_no; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_tenant_invoice_no ON public.purchase_invoice USING btree (tenant_id, invoice_no);


--
-- Name: idx_purchase_invoice_tenant_vendor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_tenant_vendor ON public.purchase_invoice USING btree (tenant_id, vendor_id);


--
-- Name: idx_purchase_invoice_vendor_balance; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_vendor_balance ON public.purchase_invoice USING btree (tenant_id, vendor_id, balance_amount) WHERE (balance_amount <> (0)::numeric);


--
-- Name: idx_purchase_invoice_vendor_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_invoice_vendor_type ON public.purchase_invoice USING btree (tenant_id, vendor_type_at_entry);


--
-- Name: idx_purchase_item_igst; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_item_igst ON public.purchase_item USING btree (igst_amount) WHERE (igst_amount > (0)::numeric);


--
-- Name: idx_purchase_item_interstate; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_item_interstate ON public.purchase_item USING btree (is_interstate) WHERE (is_interstate = true);


--
-- Name: idx_purchase_item_purchase_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_item_purchase_id ON public.purchase_item USING btree (purchase_id);


--
-- Name: idx_purchase_item_purchase_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_item_purchase_tenant ON public.purchase_item USING btree (purchase_id, tenant_id);


--
-- Name: idx_purchase_item_tenant_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_item_tenant_batch ON public.purchase_item USING btree (tenant_id, batch_id);


--
-- Name: idx_purchase_return_item_tenant_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_return_item_tenant_batch ON public.purchase_return_item USING btree (tenant_id, batch_id);


--
-- Name: idx_purchase_return_return_no_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_return_return_no_trgm ON public.purchase_return USING gin (lower((return_no)::text) public.gin_trgm_ops);


--
-- Name: idx_purchase_return_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_return_tenant_date ON public.purchase_return USING btree (tenant_id, return_date DESC);


--
-- Name: idx_purchase_return_tenant_purchase; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_return_tenant_purchase ON public.purchase_return USING btree (tenant_id, purchase_id);


--
-- Name: idx_purchase_return_tenant_type_status_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_purchase_return_tenant_type_status_date ON public.purchase_return USING btree (tenant_id, document_type, claim_status, return_date DESC);


--
-- Name: idx_sales_invoice_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_date ON public.sales_invoice USING btree (invoice_date);


--
-- Name: idx_sales_invoice_date_covering; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_date_covering ON public.sales_invoice USING btree (tenant_id, invoice_date DESC, id);


--
-- Name: idx_sales_invoice_date_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_date_tenant ON public.sales_invoice USING btree (invoice_date, tenant_id);


--
-- Name: idx_sales_invoice_invoice_no_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_invoice_no_trgm ON public.sales_invoice USING gin (lower((invoice_no)::text) public.gin_trgm_ops);


--
-- Name: idx_sales_invoice_irn_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_irn_status ON public.sales_invoice USING btree (irn_status, tenant_id) WHERE (irn_status = ANY (ARRAY['PENDING'::text, 'FAILED'::text]));


--
-- Name: idx_sales_invoice_payment_invoice_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_payment_invoice_tenant ON public.sales_invoice_payment USING btree (sales_invoice_id, tenant_id, line_no);


--
-- Name: idx_sales_invoice_pending_customer; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_pending_customer ON public.sales_invoice USING btree (tenant_id, customer_id, invoice_date) WHERE ((balance_amount > (0)::numeric) AND ((status)::text <> 'Cancelled'::text));


--
-- Name: idx_sales_invoice_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_tenant ON public.sales_invoice USING btree (tenant_id);


--
-- Name: idx_sales_invoice_tenant_customer; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_tenant_customer ON public.sales_invoice USING btree (tenant_id, customer_id);


--
-- Name: idx_sales_invoice_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_tenant_date ON public.sales_invoice USING btree (tenant_id, invoice_date DESC);


--
-- Name: idx_sales_invoice_tenant_doctor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_tenant_doctor ON public.sales_invoice USING btree (tenant_id, doctor_id);


--
-- Name: idx_sales_invoice_tenant_filing_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_tenant_filing_period ON public.sales_invoice USING btree (tenant_id, filing_period);


--
-- Name: idx_sales_invoice_tenant_invoice_no; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_invoice_tenant_invoice_no ON public.sales_invoice USING btree (tenant_id, invoice_no);


--
-- Name: idx_sales_item_igst; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_item_igst ON public.sales_item USING btree (igst_amount) WHERE (igst_amount > (0)::numeric);


--
-- Name: idx_sales_item_interstate; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_item_interstate ON public.sales_item USING btree (is_interstate) WHERE (is_interstate = true);


--
-- Name: idx_sales_item_sales_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_item_sales_tenant ON public.sales_item USING btree (sales_id, tenant_id);


--
-- Name: idx_sales_item_tenant_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_item_tenant_batch ON public.sales_item USING btree (tenant_id, batch_id);


--
-- Name: idx_sales_item_tenant_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_item_tenant_item ON public.sales_item USING btree (tenant_id, item_id);


--
-- Name: idx_sales_item_tenant_sales; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_item_tenant_sales ON public.sales_item USING btree (tenant_id, sales_id);


--
-- Name: idx_sales_payment_mode_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_payment_mode_date ON public.sales_invoice_payment USING btree (payment_mode, created_at, tenant_id);


--
-- Name: idx_sales_return_item_sales_item_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_return_item_sales_item_tenant ON public.sales_return_item USING btree (sales_item_id, tenant_id);


--
-- Name: idx_sales_return_item_tenant_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_return_item_tenant_batch ON public.sales_return_item USING btree (tenant_id, batch_id);


--
-- Name: idx_sales_return_return_no_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_return_return_no_trgm ON public.sales_return USING gin (lower((return_no)::text) public.gin_trgm_ops);


--
-- Name: idx_sales_return_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_return_tenant_date ON public.sales_return USING btree (tenant_id, return_date);


--
-- Name: idx_sales_return_tenant_return_no; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_return_tenant_return_no ON public.sales_return USING btree (tenant_id, return_no);


--
-- Name: idx_sales_return_tenant_sales; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sales_return_tenant_sales ON public.sales_return USING btree (tenant_id, sales_id);


--
-- Name: idx_shortage_procurement_tenant_status_ordered; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_shortage_procurement_tenant_status_ordered ON public.shortage USING btree (tenant_id, status, COALESCE(ordered_at, created_at) DESC, id DESC);


--
-- Name: idx_shortage_tenant_order_ref; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_shortage_tenant_order_ref ON public.shortage USING btree (tenant_id, order_ref);


--
-- Name: idx_shortage_tenant_status_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_shortage_tenant_status_created ON public.shortage USING btree (tenant_id, status, created_at DESC);


--
-- Name: idx_vendor_contact_person_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_contact_person_trgm ON public.vendor USING gin (contact_person public.gin_trgm_ops);


--
-- Name: idx_vendor_email_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_email_trgm ON public.vendor USING gin (email public.gin_trgm_ops);


--
-- Name: idx_vendor_itc_blocked; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_itc_blocked ON public.vendor USING btree (tenant_id, itc_blocked);


--
-- Name: idx_vendor_ledger_ref; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_ledger_ref ON public.vendor_ledger USING btree (tenant_id, transaction_type, reference_id);


--
-- Name: idx_vendor_ledger_vendor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_ledger_vendor ON public.vendor_ledger USING btree (tenant_id, vendor_id, transaction_date);


--
-- Name: idx_vendor_name_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_name_trgm ON public.vendor USING gin (name public.gin_trgm_ops);


--
-- Name: idx_vendor_payment_tenant_vendor_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_payment_tenant_vendor_date ON public.vendor_payment USING btree (tenant_id, vendor_id, payment_date DESC);


--
-- Name: idx_vendor_phone_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_phone_trgm ON public.vendor USING gin (phone public.gin_trgm_ops);


--
-- Name: idx_vendor_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_tenant ON public.vendor USING btree (tenant_id);


--
-- Name: idx_vendor_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_tenant_name ON public.vendor USING btree (tenant_id, name);


--
-- Name: idx_vendor_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_type ON public.vendor USING btree (tenant_id, vendor_type);


--
-- Name: uq_advance_order_tenant_order_no; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_advance_order_tenant_order_no ON public.advance_order USING btree (tenant_id, order_no);


--
-- Name: uq_app_user_tenant_username; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_app_user_tenant_username ON public.app_user USING btree (tenant_id, username);


--
-- Name: uq_brand_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_brand_tenant_name ON public.brand USING btree (tenant_id, name);


--
-- Name: uq_category_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_category_tenant_name ON public.category USING btree (tenant_id, name);


--
-- Name: uq_customer_payment_tenant_receipt_no; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_customer_payment_tenant_receipt_no ON public.customer_payment USING btree (tenant_id, receipt_no) WHERE ((receipt_no IS NOT NULL) AND ((receipt_no)::text <> ''::text));


--
-- Name: uq_customer_tenant_phone; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_customer_tenant_phone ON public.customer USING btree (tenant_id, phone) WHERE ((phone IS NOT NULL) AND ((phone)::text <> ''::text));


--
-- Name: uq_day_closure_tenant_date; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_day_closure_tenant_date ON public.day_closure USING btree (tenant_id, closure_date);


--
-- Name: uq_drug_schedule_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_drug_schedule_tenant_name ON public.drug_schedule USING btree (tenant_id, name);


--
-- Name: uq_generic_content_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_generic_content_tenant_name ON public.generic_content USING btree (tenant_id, name);


--
-- Name: uq_gl_posting_failure_source; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_gl_posting_failure_source ON public.gl_posting_failure USING btree (tenant_id, source_module, source_id) WHERE (resolved = false);


--
-- Name: uq_item_batch_tenant_item_batch_legacy; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_item_batch_tenant_item_batch_legacy ON public.item_batch USING btree (tenant_id, item_id, batch_no) WHERE (vendor_id IS NULL);


--
-- Name: uq_item_batch_tenant_item_batch_vendor; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_item_batch_tenant_item_batch_vendor ON public.item_batch USING btree (tenant_id, item_id, batch_no, vendor_id) WHERE (vendor_id IS NOT NULL);


--
-- Name: uq_item_tenant_barcode; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_item_tenant_barcode ON public.item USING btree (tenant_id, barcode) WHERE ((barcode IS NOT NULL) AND ((barcode)::text <> ''::text));


--
-- Name: uq_manufacturer_tenant_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_manufacturer_tenant_name ON public.manufacturer USING btree (tenant_id, name);


--
-- Name: uq_purchase_invoice_tenant_invoice_no; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_purchase_invoice_tenant_invoice_no ON public.purchase_invoice USING btree (tenant_id, invoice_no);


--
-- Name: uq_purchase_return_tenant_return_no; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_purchase_return_tenant_return_no ON public.purchase_return USING btree (tenant_id, return_no);


--
-- Name: uq_role_name_tenant; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_role_name_tenant ON public.role USING btree (name, tenant_id);


--
-- Name: uq_sales_invoice_tenant_invoice_no; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_sales_invoice_tenant_invoice_no ON public.sales_invoice USING btree (tenant_id, invoice_no);


--
-- Name: uq_sales_return_tenant_return_no; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_sales_return_tenant_return_no ON public.sales_return USING btree (tenant_id, return_no);


--
-- Name: uq_unit_tenant_code; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_unit_tenant_code ON public.unit USING btree (tenant_id, unit_code) WHERE ((unit_code IS NOT NULL) AND ((unit_code)::text <> ''::text));


--
-- Name: audit_log trg_audit_log_hash; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_audit_log_hash BEFORE INSERT ON public.audit_log FOR EACH ROW EXECUTE FUNCTION public.fn_audit_log_hash_chain();


--
-- Name: purchase_return_item trg_validate_purchase_return_total_items; Type: TRIGGER; Schema: public; Owner: -
--

CREATE CONSTRAINT TRIGGER trg_validate_purchase_return_total_items AFTER INSERT OR DELETE OR UPDATE ON public.purchase_return_item DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.fn_validate_purchase_return_total();


--
-- Name: purchase_item trg_validate_purchase_total_items; Type: TRIGGER; Schema: public; Owner: -
--

CREATE CONSTRAINT TRIGGER trg_validate_purchase_total_items AFTER INSERT OR DELETE OR UPDATE ON public.purchase_item DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.fn_validate_purchase_total();


--
-- Name: sales_return_item trg_validate_sales_return_total_items; Type: TRIGGER; Schema: public; Owner: -
--

CREATE CONSTRAINT TRIGGER trg_validate_sales_return_total_items AFTER INSERT OR DELETE OR UPDATE ON public.sales_return_item DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.fn_validate_sales_return_total();


--
-- Name: advance_order_activity_log advance_order_activity_log_advance_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_activity_log
    ADD CONSTRAINT advance_order_activity_log_advance_order_id_fkey FOREIGN KEY (advance_order_id) REFERENCES public.advance_order(id) ON DELETE CASCADE;


--
-- Name: advance_order_activity_log advance_order_activity_log_performed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_activity_log
    ADD CONSTRAINT advance_order_activity_log_performed_by_fkey FOREIGN KEY (performed_by) REFERENCES public.app_user(id);


--
-- Name: advance_order advance_order_converted_sale_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order
    ADD CONSTRAINT advance_order_converted_sale_id_fkey FOREIGN KEY (converted_sale_id) REFERENCES public.sales_invoice(id);


--
-- Name: advance_order advance_order_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order
    ADD CONSTRAINT advance_order_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: advance_order advance_order_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order
    ADD CONSTRAINT advance_order_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: advance_order_item advance_order_item_advance_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item
    ADD CONSTRAINT advance_order_item_advance_order_id_fkey FOREIGN KEY (advance_order_id) REFERENCES public.advance_order(id) ON DELETE CASCADE;


--
-- Name: advance_order_item advance_order_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item
    ADD CONSTRAINT advance_order_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: advance_order_item_receipt advance_order_item_receipt_advance_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_advance_order_id_fkey FOREIGN KEY (advance_order_id) REFERENCES public.advance_order(id) ON DELETE CASCADE;


--
-- Name: advance_order_item_receipt advance_order_item_receipt_advance_order_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_advance_order_item_id_fkey FOREIGN KEY (advance_order_item_id) REFERENCES public.advance_order_item(id) ON DELETE CASCADE;


--
-- Name: advance_order_item_receipt advance_order_item_receipt_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: advance_order_item_receipt advance_order_item_receipt_purchase_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_purchase_invoice_id_fkey FOREIGN KEY (purchase_invoice_id) REFERENCES public.purchase_invoice(id);


--
-- Name: advance_order_item_receipt advance_order_item_receipt_shortage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_shortage_id_fkey FOREIGN KEY (shortage_id) REFERENCES public.shortage(id);


--
-- Name: advance_order_item_receipt advance_order_item_receipt_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item_receipt
    ADD CONSTRAINT advance_order_item_receipt_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: advance_order_item advance_order_item_shortage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.advance_order_item
    ADD CONSTRAINT advance_order_item_shortage_id_fkey FOREIGN KEY (shortage_id) REFERENCES public.shortage(id);


--
-- Name: app_user app_user_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.app_user
    ADD CONSTRAINT app_user_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.role(id);


--
-- Name: audit_log audit_log_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_log
    ADD CONSTRAINT audit_log_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.app_user(id);


--
-- Name: backup_history backup_history_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.backup_history
    ADD CONSTRAINT backup_history_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: bank_reconciliation bank_reconciliation_gl_voucher_line_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_reconciliation
    ADD CONSTRAINT bank_reconciliation_gl_voucher_line_id_fkey FOREIGN KEY (gl_voucher_line_id) REFERENCES public.gl_voucher_line(id);


--
-- Name: bank_reconciliation bank_reconciliation_statement_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_reconciliation
    ADD CONSTRAINT bank_reconciliation_statement_id_fkey FOREIGN KEY (statement_id) REFERENCES public.bank_statement_import(id) ON DELETE CASCADE;


--
-- Name: bank_statement_import bank_statement_import_gl_account_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_statement_import
    ADD CONSTRAINT bank_statement_import_gl_account_id_fkey FOREIGN KEY (gl_account_id) REFERENCES public.gl_account(id);


--
-- Name: bank_statement_import bank_statement_import_imported_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bank_statement_import
    ADD CONSTRAINT bank_statement_import_imported_by_fkey FOREIGN KEY (imported_by) REFERENCES public.app_user(id);


--
-- Name: category category_parent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.category
    ADD CONSTRAINT category_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.category(id);


--
-- Name: cost_centre cost_centre_parent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cost_centre
    ADD CONSTRAINT cost_centre_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.cost_centre(id);


--
-- Name: customer_ledger customer_ledger_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: customer_payment customer_payment_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_payment
    ADD CONSTRAINT customer_payment_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: customer_payment customer_payment_sales_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.customer_payment
    ADD CONSTRAINT customer_payment_sales_invoice_id_fkey FOREIGN KEY (sales_invoice_id) REFERENCES public.sales_invoice(id);


--
-- Name: day_closure day_closure_closed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure
    ADD CONSTRAINT day_closure_closed_by_fkey FOREIGN KEY (closed_by) REFERENCES public.app_user(id);


--
-- Name: day_closure_stock_snapshot day_closure_stock_snapshot_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_stock_snapshot
    ADD CONSTRAINT day_closure_stock_snapshot_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: day_closure_stock_snapshot day_closure_stock_snapshot_closure_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_stock_snapshot
    ADD CONSTRAINT day_closure_stock_snapshot_closure_id_fkey FOREIGN KEY (closure_id) REFERENCES public.day_closure(id);


--
-- Name: day_closure_stock_snapshot day_closure_stock_snapshot_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_stock_snapshot
    ADD CONSTRAINT day_closure_stock_snapshot_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: day_closure_tax_digest day_closure_tax_digest_closure_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.day_closure_tax_digest
    ADD CONSTRAINT day_closure_tax_digest_closure_id_fkey FOREIGN KEY (closure_id) REFERENCES public.day_closure(id);


--
-- Name: expiry_return expiry_return_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.expiry_return
    ADD CONSTRAINT expiry_return_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: expiry_return expiry_return_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.expiry_return
    ADD CONSTRAINT expiry_return_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: expiry_return expiry_return_returned_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.expiry_return
    ADD CONSTRAINT expiry_return_returned_by_fkey FOREIGN KEY (returned_by) REFERENCES public.app_user(id);


--
-- Name: expiry_return expiry_return_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.expiry_return
    ADD CONSTRAINT expiry_return_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: financial_year_closure_balance financial_year_closure_balance_closure_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_balance
    ADD CONSTRAINT financial_year_closure_balance_closure_id_fkey FOREIGN KEY (closure_id) REFERENCES public.financial_year_closure(id) ON DELETE CASCADE;


--
-- Name: financial_year_closure_batch financial_year_closure_batch_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_batch
    ADD CONSTRAINT financial_year_closure_batch_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: financial_year_closure_batch financial_year_closure_batch_closure_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_batch
    ADD CONSTRAINT financial_year_closure_batch_closure_id_fkey FOREIGN KEY (closure_id) REFERENCES public.financial_year_closure(id) ON DELETE CASCADE;


--
-- Name: financial_year_closure_batch financial_year_closure_batch_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_batch
    ADD CONSTRAINT financial_year_closure_batch_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: financial_year_closure financial_year_closure_closed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure
    ADD CONSTRAINT financial_year_closure_closed_by_fkey FOREIGN KEY (closed_by) REFERENCES public.app_user(id);


--
-- Name: financial_year_closure_gst financial_year_closure_gst_closure_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_gst
    ADD CONSTRAINT financial_year_closure_gst_closure_id_fkey FOREIGN KEY (closure_id) REFERENCES public.financial_year_closure(id) ON DELETE CASCADE;


--
-- Name: financial_year_closure_item financial_year_closure_item_closure_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_item
    ADD CONSTRAINT financial_year_closure_item_closure_id_fkey FOREIGN KEY (closure_id) REFERENCES public.financial_year_closure(id) ON DELETE CASCADE;


--
-- Name: financial_year_closure_item financial_year_closure_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure_item
    ADD CONSTRAINT financial_year_closure_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: financial_year_closure financial_year_closure_reopened_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.financial_year_closure
    ADD CONSTRAINT financial_year_closure_reopened_by_fkey FOREIGN KEY (reopened_by) REFERENCES public.app_user(id);


--
-- Name: gl_account gl_account_parent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_account
    ADD CONSTRAINT gl_account_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.gl_account(id);


--
-- Name: gl_voucher gl_voucher_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher
    ADD CONSTRAINT gl_voucher_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: gl_voucher_line gl_voucher_line_account_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher_line
    ADD CONSTRAINT gl_voucher_line_account_id_fkey FOREIGN KEY (account_id) REFERENCES public.gl_account(id);


--
-- Name: gl_voucher_line gl_voucher_line_cost_centre_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher_line
    ADD CONSTRAINT gl_voucher_line_cost_centre_id_fkey FOREIGN KEY (cost_centre_id) REFERENCES public.cost_centre(id);


--
-- Name: gl_voucher_line gl_voucher_line_voucher_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gl_voucher_line
    ADD CONSTRAINT gl_voucher_line_voucher_id_fkey FOREIGN KEY (voucher_id) REFERENCES public.gl_voucher(id) ON DELETE CASCADE;


--
-- Name: gst_correction_action gst_correction_action_issue_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_correction_action
    ADD CONSTRAINT gst_correction_action_issue_id_fkey FOREIGN KEY (issue_id) REFERENCES public.gst_validation_issue(id);


--
-- Name: gst_filed_return gst_filed_return_imported_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filed_return
    ADD CONSTRAINT gst_filed_return_imported_by_fkey FOREIGN KEY (imported_by) REFERENCES public.app_user(id);


--
-- Name: gst_filing_snapshot gst_filing_snapshot_generated_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_filing_snapshot
    ADD CONSTRAINT gst_filing_snapshot_generated_by_fkey FOREIGN KEY (generated_by) REFERENCES public.app_user(id);


--
-- Name: gst_gstr1_manual_row gst_gstr1_manual_row_imported_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_gstr1_manual_row
    ADD CONSTRAINT gst_gstr1_manual_row_imported_by_fkey FOREIGN KEY (imported_by) REFERENCES public.app_user(id);


--
-- Name: gst_portal_import_batch gst_portal_import_batch_imported_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_portal_import_batch
    ADD CONSTRAINT gst_portal_import_batch_imported_by_fkey FOREIGN KEY (imported_by) REFERENCES public.app_user(id);


--
-- Name: gst_portal_purchase_doc gst_portal_purchase_doc_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_portal_purchase_doc
    ADD CONSTRAINT gst_portal_purchase_doc_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.gst_portal_import_batch(id) ON DELETE CASCADE;


--
-- Name: gst_reconciliation_action gst_reconciliation_action_action_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_action
    ADD CONSTRAINT gst_reconciliation_action_action_by_fkey FOREIGN KEY (action_by) REFERENCES public.app_user(id);


--
-- Name: gst_reconciliation_action gst_reconciliation_action_reconciliation_result_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_action
    ADD CONSTRAINT gst_reconciliation_action_reconciliation_result_id_fkey FOREIGN KEY (reconciliation_result_id) REFERENCES public.gst_reconciliation_result(id) ON DELETE CASCADE;


--
-- Name: gst_reconciliation_result gst_reconciliation_result_portal_purchase_doc_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_result
    ADD CONSTRAINT gst_reconciliation_result_portal_purchase_doc_id_fkey FOREIGN KEY (portal_purchase_doc_id) REFERENCES public.gst_portal_purchase_doc(id);


--
-- Name: gst_reconciliation_result gst_reconciliation_result_purchase_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_result
    ADD CONSTRAINT gst_reconciliation_result_purchase_invoice_id_fkey FOREIGN KEY (purchase_invoice_id) REFERENCES public.purchase_invoice(id);


--
-- Name: gst_reconciliation_result gst_reconciliation_result_reviewed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_result
    ADD CONSTRAINT gst_reconciliation_result_reviewed_by_fkey FOREIGN KEY (reviewed_by) REFERENCES public.app_user(id);


--
-- Name: gst_reconciliation_result gst_reconciliation_result_sales_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.gst_reconciliation_result
    ADD CONSTRAINT gst_reconciliation_result_sales_invoice_id_fkey FOREIGN KEY (sales_invoice_id) REFERENCES public.sales_invoice(id);


--
-- Name: h1_dispensing_register h1_dispensing_register_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.h1_dispensing_register
    ADD CONSTRAINT h1_dispensing_register_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: h1_dispensing_register h1_dispensing_register_dispensed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.h1_dispensing_register
    ADD CONSTRAINT h1_dispensing_register_dispensed_by_fkey FOREIGN KEY (dispensed_by) REFERENCES public.app_user(id);


--
-- Name: h1_dispensing_register h1_dispensing_register_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.h1_dispensing_register
    ADD CONSTRAINT h1_dispensing_register_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: h1_dispensing_register h1_dispensing_register_sale_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.h1_dispensing_register
    ADD CONSTRAINT h1_dispensing_register_sale_invoice_id_fkey FOREIGN KEY (sale_invoice_id) REFERENCES public.sales_invoice(id);


--
-- Name: held_sale held_sale_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale
    ADD CONSTRAINT held_sale_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: held_sale held_sale_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale
    ADD CONSTRAINT held_sale_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: held_sale_item held_sale_item_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_item
    ADD CONSTRAINT held_sale_item_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: held_sale_item held_sale_item_held_sale_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_item
    ADD CONSTRAINT held_sale_item_held_sale_id_fkey FOREIGN KEY (held_sale_id) REFERENCES public.held_sale(id) ON DELETE CASCADE;


--
-- Name: held_sale_item held_sale_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_item
    ADD CONSTRAINT held_sale_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: held_sale_item held_sale_item_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_item
    ADD CONSTRAINT held_sale_item_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: held_sale_payment held_sale_payment_held_sale_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.held_sale_payment
    ADD CONSTRAINT held_sale_payment_held_sale_id_fkey FOREIGN KEY (held_sale_id) REFERENCES public.held_sale(id) ON DELETE CASCADE;


--
-- Name: inventory_ledger_archive inventory_ledger_archive_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger_archive
    ADD CONSTRAINT inventory_ledger_archive_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: inventory_ledger_archive inventory_ledger_archive_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger_archive
    ADD CONSTRAINT inventory_ledger_archive_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: inventory_ledger_archive inventory_ledger_archive_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger_archive
    ADD CONSTRAINT inventory_ledger_archive_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.app_user(id);


--
-- Name: inventory_ledger_archive inventory_ledger_archive_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger_archive
    ADD CONSTRAINT inventory_ledger_archive_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: inventory_ledger inventory_ledger_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger
    ADD CONSTRAINT inventory_ledger_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: inventory_ledger inventory_ledger_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger
    ADD CONSTRAINT inventory_ledger_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: inventory_ledger inventory_ledger_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger
    ADD CONSTRAINT inventory_ledger_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.app_user(id);


--
-- Name: inventory_ledger inventory_ledger_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.inventory_ledger
    ADD CONSTRAINT inventory_ledger_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: item_analytics item_analytics_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_analytics
    ADD CONSTRAINT item_analytics_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: item_batch item_batch_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_batch
    ADD CONSTRAINT item_batch_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: item_batch item_batch_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_batch
    ADD CONSTRAINT item_batch_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: item item_brand_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_brand_id_fkey FOREIGN KEY (brand_id) REFERENCES public.brand(id);


--
-- Name: item item_category_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_category_id_fkey FOREIGN KEY (category_id) REFERENCES public.category(id);


--
-- Name: item item_drug_schedule_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_drug_schedule_id_fkey FOREIGN KEY (drug_schedule_id) REFERENCES public.drug_schedule(id);


--
-- Name: item item_item_group_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_item_group_id_fkey FOREIGN KEY (item_group_id) REFERENCES public.item_group(id);


--
-- Name: item item_manufacturer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_manufacturer_id_fkey FOREIGN KEY (manufacturer_id) REFERENCES public.manufacturer(id);


--
-- Name: item item_rack_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_rack_id_fkey FOREIGN KEY (rack_id) REFERENCES public.rack(id);


--
-- Name: item item_tax_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_tax_id_fkey FOREIGN KEY (tax_id) REFERENCES public.tax(id);


--
-- Name: item item_unit_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item
    ADD CONSTRAINT item_unit_id_fkey FOREIGN KEY (unit_id) REFERENCES public.unit(id);


--
-- Name: item_variant item_variant_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.item_variant
    ADD CONSTRAINT item_variant_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id) ON DELETE CASCADE;


--
-- Name: narcotics_register narcotics_register_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.narcotics_register
    ADD CONSTRAINT narcotics_register_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: narcotics_register narcotics_register_dispensed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.narcotics_register
    ADD CONSTRAINT narcotics_register_dispensed_by_fkey FOREIGN KEY (dispensed_by) REFERENCES public.app_user(id);


--
-- Name: narcotics_register narcotics_register_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.narcotics_register
    ADD CONSTRAINT narcotics_register_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: narcotics_register narcotics_register_sale_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.narcotics_register
    ADD CONSTRAINT narcotics_register_sale_invoice_id_fkey FOREIGN KEY (sale_invoice_id) REFERENCES public.sales_invoice(id);


--
-- Name: purchase_invoice purchase_invoice_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_invoice
    ADD CONSTRAINT purchase_invoice_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: purchase_invoice purchase_invoice_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_invoice
    ADD CONSTRAINT purchase_invoice_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: purchase_item purchase_item_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_item
    ADD CONSTRAINT purchase_item_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: purchase_item purchase_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_item
    ADD CONSTRAINT purchase_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: purchase_item purchase_item_purchase_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_item
    ADD CONSTRAINT purchase_item_purchase_id_fkey FOREIGN KEY (purchase_id) REFERENCES public.purchase_invoice(id) ON DELETE CASCADE;


--
-- Name: purchase_item purchase_item_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_item
    ADD CONSTRAINT purchase_item_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: purchase_return purchase_return_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return
    ADD CONSTRAINT purchase_return_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: purchase_return_item purchase_return_item_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return_item
    ADD CONSTRAINT purchase_return_item_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: purchase_return_item purchase_return_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return_item
    ADD CONSTRAINT purchase_return_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: purchase_return_item purchase_return_item_return_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return_item
    ADD CONSTRAINT purchase_return_item_return_id_fkey FOREIGN KEY (return_id) REFERENCES public.purchase_return(id) ON DELETE CASCADE;


--
-- Name: purchase_return_item purchase_return_item_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return_item
    ADD CONSTRAINT purchase_return_item_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: purchase_return purchase_return_purchase_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return
    ADD CONSTRAINT purchase_return_purchase_id_fkey FOREIGN KEY (purchase_id) REFERENCES public.purchase_invoice(id);


--
-- Name: purchase_return purchase_return_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.purchase_return
    ADD CONSTRAINT purchase_return_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: sales_invoice sales_invoice_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice
    ADD CONSTRAINT sales_invoice_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: sales_invoice sales_invoice_customer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice
    ADD CONSTRAINT sales_invoice_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customer(id);


--
-- Name: sales_invoice sales_invoice_doctor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice
    ADD CONSTRAINT sales_invoice_doctor_id_fkey FOREIGN KEY (doctor_id) REFERENCES public.doctor(id);


--
-- Name: sales_invoice_payment sales_invoice_payment_sales_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_invoice_payment
    ADD CONSTRAINT sales_invoice_payment_sales_invoice_id_fkey FOREIGN KEY (sales_invoice_id) REFERENCES public.sales_invoice(id) ON DELETE CASCADE;


--
-- Name: sales_item sales_item_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_item
    ADD CONSTRAINT sales_item_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: sales_item sales_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_item
    ADD CONSTRAINT sales_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: sales_item sales_item_sales_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_item
    ADD CONSTRAINT sales_item_sales_id_fkey FOREIGN KEY (sales_id) REFERENCES public.sales_invoice(id) ON DELETE CASCADE;


--
-- Name: sales_item sales_item_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_item
    ADD CONSTRAINT sales_item_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: sales_return sales_return_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return
    ADD CONSTRAINT sales_return_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.app_user(id);


--
-- Name: sales_return_item sales_return_item_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return_item
    ADD CONSTRAINT sales_return_item_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: sales_return_item sales_return_item_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return_item
    ADD CONSTRAINT sales_return_item_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: sales_return_item sales_return_item_return_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return_item
    ADD CONSTRAINT sales_return_item_return_id_fkey FOREIGN KEY (return_id) REFERENCES public.sales_return(id) ON DELETE CASCADE;


--
-- Name: sales_return_item sales_return_item_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return_item
    ADD CONSTRAINT sales_return_item_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: sales_return sales_return_sales_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sales_return
    ADD CONSTRAINT sales_return_sales_id_fkey FOREIGN KEY (sales_id) REFERENCES public.sales_invoice(id);


--
-- Name: shortage shortage_fulfilled_purchase_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shortage
    ADD CONSTRAINT shortage_fulfilled_purchase_invoice_id_fkey FOREIGN KEY (fulfilled_purchase_invoice_id) REFERENCES public.purchase_invoice(id);


--
-- Name: shortage shortage_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shortage
    ADD CONSTRAINT shortage_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: shortage shortage_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shortage
    ADD CONSTRAINT shortage_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: stock_adjustment_log stock_adjustment_log_adjusted_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_adjustment_log
    ADD CONSTRAINT stock_adjustment_log_adjusted_by_fkey FOREIGN KEY (adjusted_by) REFERENCES public.app_user(id);


--
-- Name: stock_adjustment_log stock_adjustment_log_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_adjustment_log
    ADD CONSTRAINT stock_adjustment_log_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.item_batch(id);


--
-- Name: stock_adjustment_log stock_adjustment_log_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_adjustment_log
    ADD CONSTRAINT stock_adjustment_log_item_id_fkey FOREIGN KEY (item_id) REFERENCES public.item(id);


--
-- Name: stock_adjustment_log stock_adjustment_log_variant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stock_adjustment_log
    ADD CONSTRAINT stock_adjustment_log_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES public.item_variant(id);


--
-- Name: vendor_ledger vendor_ledger_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_ledger
    ADD CONSTRAINT vendor_ledger_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- Name: vendor_payment vendor_payment_purchase_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_payment
    ADD CONSTRAINT vendor_payment_purchase_invoice_id_fkey FOREIGN KEY (purchase_invoice_id) REFERENCES public.purchase_invoice(id);


--
-- Name: vendor_payment vendor_payment_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_payment
    ADD CONSTRAINT vendor_payment_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor(id);


--
-- PostgreSQL database dump complete
--

\unrestrict MSLfWn7OINKR7wg2TmXNe2JP9lpeC7U4PzRMnvdEYGLYUsCaoRAkhVMa3RCl1Nj


-- ======================================================
-- LEGACY VIEW FROM ORIGINAL SCHEMA.SQL
-- ======================================================
CREATE OR REPLACE VIEW public.v_sales_profit AS
 SELECT si.id AS invoice_id,
    si.invoice_no,
    si.invoice_date,
    si.net_amount AS sales_amount,
    COALESCE(sum((sitem.quantity * sitem.purchase_rate_at_sale)), (0)::numeric) AS cost_amount,
    (si.net_amount - COALESCE(sum((sitem.quantity * sitem.purchase_rate_at_sale)), (0)::numeric)) AS gross_profit,
    si.tenant_id
   FROM (public.sales_invoice si
     LEFT JOIN public.sales_item sitem ON (((si.id = sitem.sales_id) AND (si.tenant_id = sitem.tenant_id))))
  WHERE ((si.status)::text <> 'Cancelled'::text)
  GROUP BY si.id, si.invoice_no, si.invoice_date, si.net_amount, si.tenant_id;
