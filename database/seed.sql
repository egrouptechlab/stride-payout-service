/*
 * Payout Service — fresh dev server setup (SQL Server).
 *
 * One consolidated script for standing up a NEW dev server: every hand-written schema patch under
 * database/ (in dependency order), then the base configuration rows with Buysimu as the dev merchant
 * (the same organisation stride-collection-service/scripts/db/seed.sql seeds) and two payout accounts:
 * mobile, M-Pesa B2C shortcode 4320889 (the same paybill Collection collects into), and bank, I&M
 * account 00102824131850.
 *
 * PREREQUISITE THIS SCRIPT DOES NOT HANDLE: the base payout schema (payout_request, payout_attempt,
 * merchant, payout_account, ...) must already exist; every patch below only ALTERs/ADDs onto it.
 * If the guard below raises "has no payout tables", restore the base schema first.
 *
 * ALSO REQUIRES: identity_dev reachable from this connection (3-part name identity_dev.dbo.*), true
 * today because payout_dev and identity_dev sit on the same SQL Server instance (169.58.178.69:1420,
 * per docker/stack.development.env). stride-identity-service's identity_mssql_patch.sql and
 * database/seed.sql must already have been run there (Buysimu is organisation registration_number
 * 'PVT-SEED0001'). Currencies and countries are copied from identity_dev with Identity's ids, so
 * Identity's later reference sync updates them instead of rejecting them as conflicts.
 *
 * DARAJA: the M-Pesa payout account is shortcode 4320889. The server's env must carry the same
 * values, or every M-Pesa payout fails with "payout source does not match Daraja shortcode":
 *   DARAJA_B2C_SHORTCODE=4320889
 *   DARAJA_BASE_URL=https://api.safaricom.co.ke (where 4320889 lives, as Collection's dev env has it)
 *   DARAJA_B2C_INITIATOR_NAME / DARAJA_B2C_CONSUMER_KEY / _CONSUMER_SECRET / security credential =
 *   that shortcode's B2C API credentials.
 *   DARAJA_B2C_RESULT_URL / DARAJA_B2C_TIMEOUT_URL = this server's public
 *   /api/v1/callbacks/safke/b2c/confirmation and /timeout URLs.
 *
 * I&M: the bank payout account is 00102824131850. The server's env must carry the same account and its
 * API credentials, or I&M payouts are refused:
 *   IMBANK_SOURCE_ACCOUNT=00102824131850, IMBANK_CONSUMER_KEY / _CONSUMER_SECRET / _CHANNEL_ID /
 *   _PUBLIC_KEY, and app.providers.im-ke.enabled=true.
 *
 * NOT seeded: the system merchant used by Finance's refunds, reversals and platform payments, and its
 * payout account links (see system_merchant_mssql.sql's and platform_payment_type_mssql.sql's runbooks
 * below), provider tariffs (provider_tariff_mssql.sql's runbook), and all transactional tables.
 *
 * Connect to the target payout database and run the whole file:
 *   sqlcmd -S <server> -d payout_dev -i database/seed.sql
 * Every step, patch and seed row alike, is safe to re-run.
 */

/* ================================================================================================
 * PART 1 — Schema patches, in the order they were introduced (the database folder's .sql files, copied verbatim
 * except for their "USE [payout]" lines: this script runs in whatever database you connect to)
 * ================================================================================================ */

IF OBJECT_ID(N'dbo.payout_request', N'U') IS NULL
   OR OBJECT_ID(N'dbo.payout_attempt', N'U') IS NULL
   OR OBJECT_ID(N'dbo.merchant', N'U') IS NULL
BEGIN
    DECLARE @db sysname = DB_NAME();
    RAISERROR(N'Database [%s] has no payout tables; nothing was changed. Connect to the payout database and re-run.', 16, 1, @db);
    SET NOEXEC ON;
END;
GO
PRINT N'Applying payout patches to [' + DB_NAME() + N']';
GO

/* ---- database/payout_type_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF COL_LENGTH(N'dbo.payout_request', N'payout_type') IS NULL
ALTER TABLE dbo.payout_request ADD payout_type nvarchar(20) NOT NULL
    CONSTRAINT df_payout_request_payout_type DEFAULT 'PAYOUT';
GO

/* ---- database/payout_method_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF COL_LENGTH(N'dbo.payout_request', N'method') IS NULL
ALTER TABLE dbo.payout_request ADD method nvarchar(32) NULL;
GO

/* ---- database/payout_outbox_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF OBJECT_ID(N'dbo.payout_outbox_event', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.payout_outbox_event (
        id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_payout_outbox_event PRIMARY KEY,
        event_id nvarchar(36) NOT NULL,
        event_type nvarchar(80) NOT NULL,
        business_key nvarchar(120) NOT NULL,
        payload nvarchar(max) NOT NULL,
        created_at datetime2(3) NOT NULL CONSTRAINT df_payout_outbox_created DEFAULT SYSUTCDATETIME(),
        published_at datetime2(3) NULL,
        attempt_count int NOT NULL CONSTRAINT df_payout_outbox_attempts DEFAULT (0),
        last_error nvarchar(500) NULL,
        CONSTRAINT uq_payout_outbox_event_id UNIQUE (event_id),
        CONSTRAINT uq_payout_outbox_business UNIQUE (event_type, business_key),
        CONSTRAINT ck_payout_outbox_json CHECK (ISJSON(payload) = 1),
        CONSTRAINT ck_payout_outbox_attempts CHECK (attempt_count >= 0)
    );
    CREATE INDEX ix_payout_outbox_pending ON dbo.payout_outbox_event (published_at, id);
END;
GO

/* ---- database/payout_async_mssql.sql ---- */
-- Columns for asynchronous API payouts. Apply BEFORE deploying: the service reads them at startup.
-- Safe to run more than once. Existing rows get no next_attempt_at, so they are never sent.
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
GO
IF COL_LENGTH(N'dbo.payout_attempt', N'next_attempt_at') IS NULL
    ALTER TABLE dbo.payout_attempt ADD next_attempt_at datetime2(3) NULL;
IF COL_LENGTH(N'dbo.payout_attempt', N'first_failed_at') IS NULL
    ALTER TABLE dbo.payout_attempt ADD first_failed_at datetime2(3) NULL;
IF COL_LENGTH(N'dbo.payout_attempt', N'try_count') IS NULL
    ALTER TABLE dbo.payout_attempt ADD try_count int NOT NULL CONSTRAINT df_payout_attempt_try_count DEFAULT (0);
GO
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_payout_attempt_due'
               AND object_id = OBJECT_ID(N'dbo.payout_attempt'))
    CREATE INDEX ix_payout_attempt_due ON dbo.payout_attempt (state, next_attempt_at)
        WHERE next_attempt_at IS NOT NULL;
GO

/* ---- database/system_merchant_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- Marks which merchant Finance's system payouts (suspense reversals and merchant refunds, sent with no
-- merchant headers) are sent as. Finance sets the two charge flags: a reversal sends applySystemCharges=false
-- and applyProviderCharges=false; a merchant refund applySystemCharges=false and applyProviderCharges=true.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF COL_LENGTH(N'dbo.merchant', N'is_system') IS NULL
ALTER TABLE dbo.merchant ADD is_system bit NOT NULL
    CONSTRAINT df_merchant_is_system DEFAULT 0;
GO
-- At most one merchant may be the system merchant.
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'uq_merchant_is_system' AND object_id = OBJECT_ID(N'dbo.merchant'))
CREATE UNIQUE INDEX uq_merchant_is_system ON dbo.merchant(is_system) WHERE is_system = 1;
GO

/*
-- DBA runbook (NOT executed by this script). Run once per environment, with real ids.
--
-- 1. Flag the platform organisation's merchant as the system merchant:
--      UPDATE dbo.merchant SET is_system = 1 WHERE organisation_id = <platform organisation id>;
--
-- 2. Give that merchant a REVERSAL merchant_service, with NO merchant_service_charge rows
--    (system payouts are never charged):
--      INSERT INTO dbo.merchant_service (merchant_id, service_code, ...)
--      SELECT id, N'REVERSAL', ... FROM dbo.merchant WHERE is_system = 1;
--
-- 2b. Give that merchant a REFUND merchant_service too (merchant refunds sent with no merchant headers),
--    also with NO merchant_service_charge rows:
--      INSERT INTO dbo.merchant_service (merchant_id, service_code, ...)
--      SELECT id, N'REFUND', ... FROM dbo.merchant WHERE is_system = 1;
--
-- 3. Assign that merchant a payout_account for every paybill that reverses (merchant_payout_account row
--    per payout_account.identifier Finance names as payoutAccountIdentifier).
--
-- 4. Assign that merchant EXACTLY ONE active Safaricom payout_account of account_type B2C_SHORTCODE
--    (an active merchant_payout_account row). A refund names no account and leaves from it; with none or
--    several active B2C_SHORTCODE accounts the refund is refused with 409 "system refund account not configured".
*/

/* ---- database/provider_tariff_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- What a payment provider charges for each kind of send (PAYOUT, REFUND, REVERSAL), priced from a fee plan
-- and recorded against a charge_type of the new category PROVIDER. Idempotent: safe to re-run.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO

-- 1. Widen the charge_type.category check to allow PROVIDER. The constraint is ck_charge_type_category in the
--    MySQL baseline, so it is looked up by that name first. Only if no constraint has that name is it found
--    another way: the check bound to the category column itself, or else a table-level check whose definition
--    names the [category] column (SQL Server stores definitions with bracketed column names). A check that
--    merely mentions the word "category" elsewhere is never dropped. Left alone if it already allows PROVIDER;
--    otherwise replaced. Safe to re-run: the second run finds ck_charge_type_category allowing PROVIDER.
DECLARE @existing sysname, @definition nvarchar(max);
SELECT @existing = cc.name, @definition = cc.definition
FROM sys.check_constraints cc
WHERE cc.parent_object_id = OBJECT_ID(N'dbo.charge_type') AND cc.name = N'ck_charge_type_category';
IF @existing IS NULL
    SELECT TOP (1) @existing = cc.name, @definition = cc.definition
    FROM sys.check_constraints cc
    LEFT JOIN sys.columns c ON c.object_id = cc.parent_object_id AND c.column_id = cc.parent_column_id
    WHERE cc.parent_object_id = OBJECT_ID(N'dbo.charge_type')
      AND (c.name = N'category' OR (cc.parent_column_id = 0 AND cc.definition LIKE N'%[[]category]%'))
    ORDER BY CASE WHEN c.name = N'category' THEN 0 ELSE 1 END, cc.name;
IF @existing IS NULL OR @definition NOT LIKE N'%PROVIDER%'
BEGIN
    IF @existing IS NOT NULL
    BEGIN
        -- EXEC (...) accepts only literals and variables, so the statement is built first.
        DECLARE @dropSql nvarchar(400) = N'ALTER TABLE dbo.charge_type DROP CONSTRAINT ' + QUOTENAME(@existing);
        EXEC sp_executesql @dropSql;
    END
    ALTER TABLE dbo.charge_type ADD CONSTRAINT ck_charge_type_category
        CHECK (category IN (N'REVENUE', N'PASS_THROUGH', N'PAYABLE', N'PROVIDER'));
END
GO

-- 2. provider_tariff. payment_provider_id, charge_type_id and fee_plan_id copy the full type of the id they
--    reference, including precision/scale (numeric(19,0)) or length, so the foreign key is valid whatever
--    those columns are: SQL Server refuses a key whose columns differ in length or scale.
IF OBJECT_ID(N'dbo.provider_tariff', N'U') IS NULL
BEGIN
    DECLARE @chargeTypeIdType nvarchar(64), @providerIdType nvarchar(64), @feePlanIdType nvarchar(64);
    WITH id_types AS (
        SELECT c.object_id,
               CASE
                   WHEN t.name IN (N'decimal', N'numeric')
                       THEN t.name + N'(' + CAST(c.precision AS nvarchar(3)) + N',' + CAST(c.scale AS nvarchar(3)) + N')'
                   WHEN t.name IN (N'char', N'varchar', N'binary', N'varbinary')
                       THEN t.name + N'(' + CASE WHEN c.max_length = -1 THEN N'max' ELSE CAST(c.max_length AS nvarchar(5)) END + N')'
                   WHEN t.name IN (N'nchar', N'nvarchar')
                       THEN t.name + N'(' + CASE WHEN c.max_length = -1 THEN N'max' ELSE CAST(c.max_length / 2 AS nvarchar(5)) END + N')'
                   ELSE t.name
               END AS type_definition
        FROM sys.columns c
        JOIN sys.types t ON t.user_type_id = c.system_type_id
        WHERE c.name = N'id'
          AND c.object_id IN (OBJECT_ID(N'dbo.charge_type'), OBJECT_ID(N'dbo.payment_provider'), OBJECT_ID(N'dbo.fee_plan'))
    )
    SELECT @chargeTypeIdType = MAX(CASE WHEN object_id = OBJECT_ID(N'dbo.charge_type') THEN type_definition END),
           @providerIdType   = MAX(CASE WHEN object_id = OBJECT_ID(N'dbo.payment_provider') THEN type_definition END),
           @feePlanIdType    = MAX(CASE WHEN object_id = OBJECT_ID(N'dbo.fee_plan') THEN type_definition END)
    FROM id_types;
    -- A missing id would make the statement below NULL, which EXEC runs as nothing, silently.
    IF @chargeTypeIdType IS NULL OR @providerIdType IS NULL OR @feePlanIdType IS NULL
        THROW 50001, N'dbo.charge_type, dbo.payment_provider and dbo.fee_plan must each have an id column.', 1;
    EXEC (N'CREATE TABLE dbo.provider_tariff (
        id                  bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_provider_tariff PRIMARY KEY,
        payment_provider_id ' + @providerIdType + N' NOT NULL CONSTRAINT fk_provider_tariff_provider
                                REFERENCES dbo.payment_provider(id),
        payout_type         nvarchar(16) NOT NULL CONSTRAINT ck_provider_tariff_type
                                CHECK (payout_type IN (N''PAYOUT'', N''REFUND'', N''REVERSAL'')),
        charge_type_id      ' + @chargeTypeIdType + N' NOT NULL CONSTRAINT fk_provider_tariff_charge_type
                                REFERENCES dbo.charge_type(id),
        fee_plan_id         ' + @feePlanIdType + N' NOT NULL CONSTRAINT fk_provider_tariff_fee_plan
                                REFERENCES dbo.fee_plan(id),
        effective_from      datetime2(3) NOT NULL,
        effective_to        datetime2(3) NULL,
        status              nvarchar(16) NOT NULL,
        status_description  nvarchar(255) NULL,
        created_by          bigint NULL,
        updated_by          bigint NULL,
        created_at          datetime2(3) NOT NULL CONSTRAINT df_provider_tariff_created DEFAULT SYSUTCDATETIME(),
        updated_at          datetime2(3) NOT NULL CONSTRAINT df_provider_tariff_updated DEFAULT SYSUTCDATETIME()
    )');
END
GO
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_provider_tariff_lookup' AND object_id = OBJECT_ID(N'dbo.provider_tariff'))
CREATE INDEX ix_provider_tariff_lookup ON dbo.provider_tariff(payment_provider_id, payout_type, status);
GO

/*
-- DBA runbook (NOT executed by this script). Run once per environment, with real ids and rates.
--
-- 1. The PROVIDER charge type for Safaricom. Not mandatory and with no default plan: it is never priced as a
--    system charge, only through provider_tariff.
--      INSERT INTO dbo.charge_type (code, name, category, ledger_account_code, calculation_base, is_mandatory,
--                                   default_fee_plan_id, default_paid_by, sort_order, status)
--      VALUES (N'SAF_KE_PROVIDER_FEE', N'Safaricom provider fee', N'PROVIDER', N'PROVIDER_FEE', N'AMOUNT', 0,
--              NULL, N'MERCHANT', 90, N'ACTIVE');
--
-- 2. Safaricom's B2C fee plan, as FLAT_BANDS tiers (one fee_plan_tier per band; the bands must cover every
--    amount a send can have, with no gaps or overlaps, exactly as for any other fee plan):
--      INSERT INTO dbo.fee_plan (code, name, currency_id, status, status_description)
--      VALUES (N'SAF_KE_B2C', N'Safaricom B2C tariff', <KES currency id>, N'ACTIVE', N'Available for new charge assignments');
--      INSERT INTO dbo.fee_plan_tier (fee_plan_id, fee_type, min_amount, max_amount, fixed_fee, fee_percent, min_fee, max_fee)
--      SELECT id, N'FLAT_BANDS', <min>, <max or NULL>, <Safaricom fee for the band>, 0, 0, NULL
--      FROM dbo.fee_plan WHERE code = N'SAF_KE_B2C';      -- repeat per band
--
-- 3. One tariff row per send type, all pointing at the same charge type and plan (use a separate plan where
--    Safaricom's rate differs by type). Only AFTER Finance's merchant-refund build is live and each merchant's
--    fee plan has been checked for a provider cost already inside Stride's fee: an older Finance cannot post the
--    PROVIDER_FEE line a tariff adds to its merchant payouts. effective_from / effective_to are stored in UTC
--    (the API at /config/provider-tariffs takes East Africa Time), hence SYSUTCDATETIME() below:
--      INSERT INTO dbo.provider_tariff (payment_provider_id, payout_type, charge_type_id, fee_plan_id,
--                                       effective_from, effective_to, status)
--      SELECT p.id, v.payout_type, ct.id, fp.id, SYSUTCDATETIME(), NULL, N'ACTIVE'
--      FROM dbo.payment_provider p
--      CROSS JOIN (VALUES (N'PAYOUT'), (N'REFUND'), (N'REVERSAL')) AS v (payout_type)
--      JOIN dbo.charge_type ct ON ct.code = N'SAF_KE_PROVIDER_FEE'
--      JOIN dbo.fee_plan fp ON fp.code = N'SAF_KE_B2C'
--      WHERE p.code = N'SAF_KE';
--
-- At most one ACTIVE tariff may be in effect for a provider and type at any time; a payout that finds two
-- is refused. To change a rate, set effective_to on the old row and add a new row starting then.
*/

/* ---- database/platform_payment_type_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- Adds the system payout type PLATFORM_PAYMENT: Finance pays a payee from an account of the system merchant,
-- sent with no merchant headers, applySystemCharges=false and applyProviderCharges=true (as REFUND is).
-- payout_request.payout_type (nvarchar(20)) has no check constraint, so only provider_tariff, whose
-- payout_type check lists the types, needs widening. Idempotent: safe to re-run, and a no-op where
-- provider_tariff_mssql.sql has not been applied yet (apply it first, then this).
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF OBJECT_ID(N'dbo.provider_tariff', N'U') IS NOT NULL
BEGIN
    DECLARE @definition nvarchar(max);
    SELECT @definition = definition FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.provider_tariff') AND name = N'ck_provider_tariff_type';
    IF @definition IS NULL OR @definition NOT LIKE N'%PLATFORM_PAYMENT%'
    BEGIN
        IF @definition IS NOT NULL
            ALTER TABLE dbo.provider_tariff DROP CONSTRAINT ck_provider_tariff_type;
        ALTER TABLE dbo.provider_tariff ADD CONSTRAINT ck_provider_tariff_type
            CHECK (payout_type IN (N'PAYOUT', N'REFUND', N'REVERSAL', N'PLATFORM_PAYMENT'));
    END
END
GO

/*
-- DBA runbook (NOT executed by this script). Run once per environment, with real ids.
--
-- 1. Give the system merchant (merchant.is_system = 1; see system_merchant_mssql.sql) a PLATFORM_PAYMENT
--    merchant_service, with NO merchant_service_charge rows (Finance sends applySystemCharges=false):
--      INSERT INTO dbo.merchant_service (merchant_id, service_code, ...)
--      SELECT id, N'PLATFORM_PAYMENT', ... FROM dbo.merchant WHERE is_system = 1;
--    Without it a quote is refused 400 "unknown payout service". Copy the other columns (status, limits,
--    currency) from the system merchant's REFUND service row.
--
-- 2. Assign the system merchant (merchant_payout_account, status ACTIVE) every payout_account a platform
--    payment may leave from; Finance names it by payout_account.identifier in payoutAccountIdentifier:
--      - the Safaricom B2C_SHORTCODE account(s), for M-Pesa platform payments (this may be the same B2C
--        account refunds already use; assigning more than one active B2C_SHORTCODE account still breaks
--        REFUNDS, which need exactly one, so a second shortcode needs a decision from Finance first);
--      - the I&M BANK_ACCOUNT account (payment_provider IM_KE, configured in the I&M settings), for bank
--        platform payments.
--    An identifier not assigned to the system merchant is refused 400 "unknown payout account".
--
-- 3. Optional provider fee: one provider_tariff row per provider with payout_type PLATFORM_PAYMENT (same
--    shape as provider_tariff_mssql.sql step 3). With none, the quote's merchantCharges is 0. At most one
--    ACTIVE tariff in effect per provider and type.
--
-- 4. Finance must be deployed with PLATFORM_PAYMENT support before the service row is added.
*/

/* ---- database/provider_raw_traffic_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF OBJECT_ID(N'dbo.provider_inbound_message', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.provider_inbound_message (
        id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_provider_inbound_message PRIMARY KEY,
        created_at datetime2(3) NOT NULL CONSTRAINT df_provider_inbound_message_created DEFAULT SYSUTCDATETIME(),
        provider nvarchar(32) NOT NULL,
        operation nvarchar(80) NOT NULL,
        raw_body nvarchar(max) NOT NULL,
        payout_id bigint NULL
    );
    CREATE INDEX ix_provider_inbound_message_created ON dbo.provider_inbound_message (created_at);
    CREATE INDEX ix_provider_inbound_message_payout ON dbo.provider_inbound_message (payout_id);
END;
GO
IF OBJECT_ID(N'dbo.provider_outbound_call', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.provider_outbound_call (
        id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_provider_outbound_call PRIMARY KEY,
        created_at datetime2(3) NOT NULL CONSTRAINT df_provider_outbound_call_created DEFAULT SYSUTCDATETIME(),
        provider nvarchar(32) NOT NULL,
        operation nvarchar(80) NOT NULL,
        payout_id bigint NULL,
        request_body nvarchar(max) NOT NULL,
        response_status int NULL,
        response_body nvarchar(max) NULL
    );
    CREATE INDEX ix_provider_outbound_call_created ON dbo.provider_outbound_call (created_at);
    CREATE INDEX ix_provider_outbound_call_payout ON dbo.provider_outbound_call (payout_id);
END;
GO

/* ---- outbox retry column (PayoutOutboxEvent.nextAttemptAt; no standalone patch file in database/) ---- */
IF COL_LENGTH(N'dbo.payout_outbox_event', N'next_attempt_at') IS NULL
    ALTER TABLE dbo.payout_outbox_event ADD next_attempt_at datetime2(3) NULL;
GO

/* ---- database/status_description_mssql.sql ---- */
-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- Gives every table with a status a nullable status_description, so each maps to StatusEntity.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
IF COL_LENGTH(N'dbo.bank', N'status_description') IS NULL
ALTER TABLE dbo.bank ADD status_description nvarchar(255) NULL;
GO
IF COL_LENGTH(N'dbo.charge_type', N'status_description') IS NULL
ALTER TABLE dbo.charge_type ADD status_description nvarchar(255) NULL;
GO
IF COL_LENGTH(N'dbo.merchant_webhook_endpoint', N'status_description') IS NULL
ALTER TABLE dbo.merchant_webhook_endpoint ADD status_description nvarchar(255) NULL;
GO
-- provider_tariff exists only where database/provider_tariff_mssql.sql has been applied.
IF OBJECT_ID(N'dbo.provider_tariff', N'U') IS NOT NULL
   AND COL_LENGTH(N'dbo.provider_tariff', N'status_description') IS NULL
ALTER TABLE dbo.provider_tariff ADD status_description nvarchar(255) NULL;
GO

/* ---- database/updated_at_mssql.sql ---- */
-- Every table has both created_at and updated_at; adds updated_at where it is missing.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO
BEGIN TRY
    IF OBJECT_ID(N'dbo.charge_type', N'U') IS NULL
        THROW 50001, 'dbo.charge_type not found: connect to the payout database before running this script.', 1;

    BEGIN TRANSACTION;

    DECLARE @tables TABLE (name sysname NOT NULL);
    INSERT INTO @tables (name) VALUES
        (N'country'),
        (N'currency'),
        (N'payout_charge'),
        (N'merchant_webhook_attempt'),
        (N'provider_payout_callback'),
        (N'provider_inbound_message'),
        (N'provider_outbound_call'),
        (N'payout_outbox_event');

    DECLARE @table sysname, @sql nvarchar(max);
    DECLARE table_cursor CURSOR LOCAL FAST_FORWARD FOR SELECT name FROM @tables;
    OPEN table_cursor;
    FETCH NEXT FROM table_cursor INTO @table;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        IF OBJECT_ID(N'dbo.' + @table, N'U') IS NULL
            PRINT N'updated_at: dbo.' + @table + N' not found, skipped (apply the patch that creates it, then re-run).';
        ELSE
        BEGIN
            IF COL_LENGTH(N'dbo.' + @table, N'created_at') IS NULL
            BEGIN
                SET @sql = N'ALTER TABLE dbo.' + QUOTENAME(@table) + N' ADD created_at datetime2(3) NOT NULL '
                    + N'CONSTRAINT ' + QUOTENAME(N'df_' + @table + N'_created') + N' DEFAULT SYSUTCDATETIME();';
                EXEC sys.sp_executesql @sql;
            END;
            IF COL_LENGTH(N'dbo.' + @table, N'updated_at') IS NULL
            BEGIN
                SET @sql = N'ALTER TABLE dbo.' + QUOTENAME(@table) + N' ADD updated_at datetime2(3) NOT NULL '
                    + N'CONSTRAINT ' + QUOTENAME(N'df_' + @table + N'_updated') + N' DEFAULT SYSUTCDATETIME();';
                EXEC sys.sp_executesql @sql;
                -- No row has a recorded change, so each existing row was last touched when it was created.
                SET @sql = N'UPDATE dbo.' + QUOTENAME(@table) + N' SET updated_at = created_at;';
                EXEC sys.sp_executesql @sql;
            END;
        END;
        FETCH NEXT FROM table_cursor INTO @table;
    END;
    CLOSE table_cursor;
    DEALLOCATE table_cursor;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

PRINT N'updated_at: OK';
GO

/* ---- database/reversal_transaction_destination_mssql.sql ---- */
-- Lets ck_payout_delivery_method accept a reversal to its original transaction (destination_type TRANSACTION).
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO

BEGIN TRY
    IF OBJECT_ID(N'dbo.payout_request', N'U') IS NULL
        THROW 50001, 'dbo.payout_request not found: connect to the payout database before running this script.', 1;

    IF EXISTS (SELECT 1 FROM sys.check_constraints
               WHERE parent_object_id = OBJECT_ID(N'dbo.payout_request')
                 AND name = N'ck_payout_delivery_method' AND definition LIKE N'%TRANSACTION%')
    BEGIN
        PRINT N'reversal_transaction_destination: already applied, nothing to do.';
        RETURN;
    END;

    BEGIN TRANSACTION;

    IF EXISTS (SELECT 1 FROM sys.check_constraints
               WHERE parent_object_id = OBJECT_ID(N'dbo.payout_request') AND name = N'ck_payout_delivery_method')
        ALTER TABLE dbo.payout_request DROP CONSTRAINT ck_payout_delivery_method;

    ALTER TABLE dbo.payout_request WITH CHECK ADD CONSTRAINT ck_payout_delivery_method CHECK (
        delivery_method IS NULL
        OR (destination_type IN (N'MOBILE_MONEY', N'TRANSACTION') AND delivery_method = N'MOBILE_MONEY')
        OR (destination_type IN (N'TILL', N'PAYBILL') AND delivery_method = N'B2B')
        OR (destination_type = N'BANK_ACCOUNT' AND delivery_method IN (N'PESALINK', N'RTGS')));

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

PRINT N'reversal_transaction_destination: OK';
GO

SET NOEXEC OFF;
GO

/* ================================================================================================
 * PART 2 — Base configuration + Buysimu (from stride-identity-service/database/seed.sql)
 * ================================================================================================ */
SET NOCOUNT ON;
SET XACT_ABORT ON;
/* Required for filtered/unique indexes (merchant_code etc.); sqlcmd defaults QUOTED_IDENTIFIER off. */
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
GO

/* Fail loudly rather than seed a merchant row with no real organisation behind it. */
IF NOT EXISTS (SELECT 1 FROM identity_dev.dbo.organisation WHERE registration_number = N'PVT-SEED0001')
    THROW 50010, N'identity_dev has no organisation PVT-SEED0001 (Buysimu). Run stride-identity-service/database/seed.sql against identity_dev first.', 1;
IF NOT EXISTS (SELECT 1 FROM identity_dev.dbo.country WHERE country_code = N'KE')
    THROW 50011, N'identity_dev has no country KE. Run stride-identity-service/database/identity_mssql_patch.sql against identity_dev first.', 1;
GO

/* Currency and country ids must equal Identity's: Identity's reference sync matches on id and rejects
 * a code that already sits under a different local id. A row left over from an older seed under a
 * different id stops the script before anything is written. */
IF EXISTS (SELECT 1 FROM currency c
           JOIN identity_dev.dbo.currency i
             ON (i.currency_code COLLATE DATABASE_DEFAULT = c.currency_code AND i.id <> c.id)
             OR (i.id = c.id AND i.currency_code COLLATE DATABASE_DEFAULT <> c.currency_code))
    THROW 50012, N'A currency here has a different id from identity_dev. Fix or delete it, then re-run.', 1;
IF EXISTS (SELECT 1 FROM country c
           JOIN identity_dev.dbo.country i
             ON (i.country_code COLLATE DATABASE_DEFAULT = c.country_code AND i.id <> c.id)
             OR (i.id = c.id AND i.country_code COLLATE DATABASE_DEFAULT <> c.country_code))
    THROW 50013, N'A country here has a different id from identity_dev. Fix or delete it, then re-run.', 1;
GO

/* The two payout accounts. Each must equal the service's config, or its payouts are refused:
 * the M-Pesa one DARAJA_B2C_SHORTCODE (paybills.payout1.shortcode), the I&M one IMBANK_SOURCE_ACCOUNT. */
DECLARE @b2c_shortcode  nvarchar(40) = N'4320889';
DECLARE @imbank_account nvarchar(40) = N'00102824131850';

BEGIN TRANSACTION;

/* ---------------------------------------------------------------- currency (from identity_dev) */
INSERT INTO currency (id, currency_code, numeric_code, name, is_deleted)
SELECT i.id, i.currency_code, i.numeric_code, i.name, 0
FROM identity_dev.dbo.currency i
WHERE NOT EXISTS (SELECT 1 FROM currency c WHERE c.id = i.id);

/* ----------------------------------------------------------------- country (from identity_dev) */
/* Enablement is Payout's own decision, not Identity's: only Kenya is switched on. */
INSERT INTO country (id, country_code, alpha3_code, numeric_code, name, currency_id, dial_code,
                     national_number_length, is_enabled, is_deleted)
SELECT i.id, i.country_code, i.alpha3_code, i.numeric_code, i.name, cur.id, i.dial_code,
       i.national_number_length,
       CASE WHEN i.country_code = N'KE' THEN 1 ELSE 0 END, 0
FROM identity_dev.dbo.country i
JOIN identity_dev.dbo.currency icur ON icur.id = i.currency_id
JOIN currency cur ON cur.currency_code = icur.currency_code COLLATE DATABASE_DEFAULT
WHERE i.is_deleted = 0
  AND NOT EXISTS (SELECT 1 FROM country c WHERE c.id = i.id);

UPDATE country SET is_enabled = 1 WHERE country_code = N'KE' AND is_enabled = 0;

/* -------------------------------------------------------------------- bank */
/* Kenyan bank catalog, keyed on (country_id, bank_code), matching uq_bank_code. Bank 57 (I&M) is
 * the bank payout account's bank; bank_code is what a BANK_ACCOUNT payout request sends. */
INSERT INTO bank (country_id, bank_code, name, swift_bic, status)
SELECT c.id, v.bank_code, v.name, v.swift_bic, N'ACTIVE'
FROM (VALUES
    (N'01', N'KCB Bank Kenya',                N'KCBLKENX'),
    (N'02', N'Standard Chartered Bank Kenya', N'SCBLKENX'),
    (N'03', N'Absa Bank Kenya',               N'BARCKENX'),
    (N'07', N'NCBA Bank Kenya',               N'CBAFKENX'),
    (N'11', N'Co-operative Bank of Kenya',    N'KCOOKENA'),
    (N'31', N'Stanbic Bank Kenya',            N'SBICKENX'),
    (N'57', N'I&M Bank',                      N'IMBLKENA'),
    (N'63', N'Diamond Trust Bank Kenya',      N'DTKEKENA'),
    (N'68', N'Equity Bank Kenya',             N'EQBLKENA'),
    (N'70', N'Family Bank',                   N'FABLKENA')
) AS v (bank_code, name, swift_bic)
JOIN country c ON c.country_code = N'KE'
WHERE NOT EXISTS (SELECT 1 FROM bank b WHERE b.country_id = c.id AND b.bank_code = v.bank_code);

/* -------------------------------------------------------- payment_provider */
/* One provider per payout account: SAF_KE and IM_KE are the codes the Daraja B2C and I&M handlers
 * register under. */
INSERT INTO payment_provider (code, name, provider_type, country_id, status, status_description)
SELECT v.code, v.name, v.provider_type, c.id, N'ACTIVE', N'Available for dispatch'
FROM (VALUES
    (N'SAF_KE', N'Safaricom M-Pesa', N'MOBILE_MONEY'),
    (N'IM_KE',  N'I&M Bank',         N'BANK')
) AS v (code, name, provider_type)
JOIN country c ON c.country_code = N'KE'
WHERE NOT EXISTS (SELECT 1 FROM payment_provider p WHERE p.code = v.code);

/* ---------------------------------------------------------- payout_account */
/* The two accounts Buysimu pays out from: mobile (M-Pesa B2C shortcode) and bank (I&M, bank 57).
 * Keyed on (payment_provider_id, identifier), matching uq_payout_account_identifier.
 * status_description matches PayoutAccountStatus.ACTIVE.description(). */
INSERT INTO payout_account (payment_provider_id, account_type, identifier, name, currency_id, bank_id,
                            credential_ref, low_balance_threshold, status, status_description,
                            created_by, updated_by)
SELECT p.id, v.account_type, v.identifier, v.name, cur.id, b.id,
       NULL, 0.00, N'ACTIVE', N'Available to fund payouts', NULL, NULL
FROM (VALUES
    (1, N'SAF_KE', N'B2C_SHORTCODE', @b2c_shortcode,  N'M-Pesa B2C ' + @b2c_shortcode, NULL),
    (2, N'IM_KE',  N'BANK_ACCOUNT',  @imbank_account, N'I&M disbursement account',     N'57')
) AS v (ord, provider_code, account_type, identifier, name, bank_code)
JOIN payment_provider p ON p.code = v.provider_code
JOIN currency cur       ON cur.currency_code = N'KES'
LEFT JOIN bank b        ON b.bank_code = v.bank_code AND b.country_id = p.country_id
WHERE NOT EXISTS (SELECT 1 FROM payout_account a
                  WHERE a.payment_provider_id = p.id AND a.identifier = v.identifier)
ORDER BY v.ord;

/* ---------------------------------------------------------------- fee_plan */
/* status_description matches FeePlanStatus.ACTIVE.description() in the Java enum. */
INSERT INTO fee_plan (code, name, currency_id, status, status_description)
SELECT v.code, v.name, cur.id, N'ACTIVE', N'Available for new charge assignments'
FROM (VALUES
    (N'B2C_MOBILE_STD_2026', N'Mobile money B2C - standard 2026'),
    (N'BANK_STD_2026',       N'Bank transfer - 0.5% (min 50, max 500)')
) AS v (code, name)
JOIN currency cur ON cur.currency_code = N'KES'
WHERE NOT EXISTS (SELECT 1 FROM fee_plan f WHERE f.code = v.code);

/* ----------------------------------------------------------- fee_plan_tier */
/* Keyed on (fee_plan_id, min_amount), matching uq_fee_plan_tier_start. Bands must cover every
 * amount the services allow: a payout whose amount matches no tier is refused. B2C bands run
 * 1–250,000 (MOBILE_MONEY max); the bank plan is one open-ended percentage tier. */
INSERT INTO fee_plan_tier (fee_plan_id, fee_type, min_amount, max_amount, fixed_fee, fee_percent,
                           min_fee, max_fee)
SELECT f.id, v.fee_type, v.min_amount, v.max_amount, v.fixed_fee, v.fee_percent, v.min_fee, v.max_fee
FROM (VALUES
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS',     1.00,   1000.00, 15.00, 0.00,  0.00,   NULL),
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS',  1001.00,  10000.00, 25.00, 0.00,  0.00,   NULL),
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS', 10001.00,  50000.00, 30.00, 0.00,  0.00,   NULL),
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS', 50001.00, 250000.00, 35.00, 0.00,  0.00,   NULL),
    (N'BANK_STD_2026',       N'PERCENT',        1.00,      NULL,  0.00, 0.50, 50.00, 500.00)
) AS v (fee_plan_code, fee_type, min_amount, max_amount, fixed_fee, fee_percent, min_fee, max_fee)
JOIN fee_plan f ON f.code = v.fee_plan_code
WHERE NOT EXISTS (SELECT 1 FROM fee_plan_tier t
                  WHERE t.fee_plan_id = f.id AND t.min_amount = v.min_amount);

/* ------------------------------------------------------------- charge_type */
/* Not mandatory: it applies only where a merchant_service_charge assigns it. */
INSERT INTO charge_type (code, name, category, ledger_account_code, calculation_base,
                         base_charge_type_id, is_mandatory, default_fee_plan_id, default_paid_by,
                         sort_order, status)
SELECT v.code, v.name, v.category, v.ledger_account_code, v.calculation_base,
       NULL, v.is_mandatory, NULL, v.default_paid_by, v.sort_order, N'ACTIVE'
FROM (VALUES
    (N'PLATFORM_FEE', N'Platform processing fee', N'REVENUE', N'FEE_REVENUE', N'AMOUNT', 0, N'MERCHANT', 10)
) AS v (code, name, category, ledger_account_code, calculation_base, is_mandatory, default_paid_by, sort_order)
WHERE NOT EXISTS (SELECT 1 FROM charge_type t WHERE t.code = v.code);

/* ------------------------------------------------------- merchant (Buysimu) */
/* organisation_id is resolved from identity_dev, not guessed, exactly as the Collection seed does.
 * Identity also pushes this merchant over REST (PUT /internal/identity/merchants/{organisationId});
 * that call finds this row by organisation_id and updates it. Only identity_status ACTIVE may pay out. */
INSERT INTO merchant (organisation_id, trading_name, email, country_id, identity_status,
                      merchant_code, industry_mcc, is_system, is_deleted)
SELECT o.id, N'Buysimu', N'info@buysimu.example', ke.id, N'ACTIVE', N'BUYSIMU', NULL, 0, 0
FROM identity_dev.dbo.organisation o
JOIN country ke ON ke.country_code = N'KE'
WHERE o.registration_number = N'PVT-SEED0001'
  AND NOT EXISTS (SELECT 1 FROM merchant m
                  WHERE m.organisation_id = o.id OR m.merchant_code = N'BUYSIMU');

/* Every row below hangs off Buysimu, found through its organisation. */
DECLARE @merchant_id bigint = (
    SELECT m.id FROM merchant m
    JOIN identity_dev.dbo.organisation o ON o.id = m.organisation_id
    WHERE o.registration_number = N'PVT-SEED0001');
IF @merchant_id IS NULL
    THROW 50014, N'Buysimu was not seeded: merchant_code BUYSIMU already belongs to another organisation.', 1;

/* ------------------------------------------------ merchant_payout_account */
/* Buysimu may pay out from both seeded accounts. status_description matches
 * ActiveStatus.ACTIVE.description(). */
INSERT INTO merchant_payout_account (merchant_id, payout_account_id, status, status_description,
                                     created_by, updated_by)
SELECT @merchant_id, a.id, N'ACTIVE', N'In use', NULL, NULL
FROM payout_account a
JOIN payment_provider p ON p.id = a.payment_provider_id
WHERE (   (p.code = N'SAF_KE' AND a.identifier = @b2c_shortcode)
       OR (p.code = N'IM_KE'  AND a.identifier = @imbank_account))
  AND NOT EXISTS (SELECT 1 FROM merchant_payout_account x
                  WHERE x.merchant_id = @merchant_id AND x.payout_account_id = a.id);

/* ------------------------------------------------------- merchant_service */
/* Keyed on (merchant_id, service_code), matching uq_merchant_service_code. approval_threshold
 * NULL = no approval step (0 would hold every payout for approval). Limits must satisfy
 * min >= 1, max >= min, daily_limit >= max. */
INSERT INTO merchant_service (merchant_id, service_code, min_amount, max_amount, daily_limit,
                              approval_threshold, status, status_description, created_by, updated_by)
SELECT @merchant_id, v.service_code, v.min_amount, v.max_amount, v.daily_limit,
       NULL, N'ACTIVE', N'Accepting new payouts', NULL, NULL
FROM (VALUES
    (1, N'MOBILE_MONEY',   10.00,  250000.00,  3000000.00),
    (2, N'BANK_TRANSFER', 100.00, 5000000.00, 10000000.00)
) AS v (ord, service_code, min_amount, max_amount, daily_limit)
WHERE NOT EXISTS (SELECT 1 FROM merchant_service s
                  WHERE s.merchant_id = @merchant_id AND s.service_code = v.service_code)
ORDER BY v.ord;

/* ------------------------------------------------ merchant_service_charge */
/* PLATFORM_FEE on each service, paid by the merchant (added to the merchant debit). Keyed on
 * (merchant_service_id, charge_type_id, effective_from), matching uq_msc_start. */
INSERT INTO merchant_service_charge (merchant_service_id, charge_type_id, fee_plan_id, paid_by,
                                     payee_ref, effective_from, effective_to, created_by, updated_by)
SELECT s.id, ct.id, fp.id, v.paid_by, NULL, v.effective_from, NULL, NULL, NULL
FROM (VALUES
    (1, N'MOBILE_MONEY',  N'PLATFORM_FEE', N'B2C_MOBILE_STD_2026', N'MERCHANT', CAST('2026-01-01T00:00:00' AS datetime2(3))),
    (2, N'BANK_TRANSFER', N'PLATFORM_FEE', N'BANK_STD_2026',       N'MERCHANT', CAST('2026-01-01T00:00:00' AS datetime2(3)))
) AS v (ord, service_code, charge_type_code, fee_plan_code, paid_by, effective_from)
JOIN merchant_service s  ON s.merchant_id = @merchant_id AND s.service_code = v.service_code
JOIN charge_type ct      ON ct.code = v.charge_type_code
JOIN fee_plan fp         ON fp.code = v.fee_plan_code
WHERE NOT EXISTS (SELECT 1 FROM merchant_service_charge x
                  WHERE x.merchant_service_id = s.id AND x.charge_type_id = ct.id
                    AND x.effective_from = v.effective_from)
ORDER BY v.ord;

/* ---------------------------------------------- merchant_webhook_endpoint */
/* Where Buysimu's PAYOUTS webhooks are delivered. Keyed on (merchant_id, event_group), matching
 * uq_merchant_webhook_endpoint; the URL must be https. buysimu.example does not resolve — point
 * this at a real receiver (e.g. a webhook.site URL) to see deliveries succeed in dev. */
INSERT INTO merchant_webhook_endpoint (merchant_id, event_group, url, signing_secret_ref, status,
                                       created_by, updated_by)
SELECT @merchant_id, v.event_group, v.url, NULL, N'ACTIVE', NULL, NULL
FROM (VALUES
    (N'PAYOUTS', N'https://buysimu.example/payouts/cb')
) AS v (event_group, url)
WHERE NOT EXISTS (SELECT 1 FROM merchant_webhook_endpoint e
                  WHERE e.merchant_id = @merchant_id AND e.event_group = v.event_group);

COMMIT TRANSACTION;

/* Summary */
SELECT 'currency' AS tbl, COUNT(*) AS rows FROM currency
UNION ALL SELECT 'country',                   COUNT(*) FROM country
UNION ALL SELECT 'bank',                      COUNT(*) FROM bank
UNION ALL SELECT 'payment_provider',          COUNT(*) FROM payment_provider
UNION ALL SELECT 'payout_account',            COUNT(*) FROM payout_account
UNION ALL SELECT 'fee_plan',                  COUNT(*) FROM fee_plan
UNION ALL SELECT 'fee_plan_tier',             COUNT(*) FROM fee_plan_tier
UNION ALL SELECT 'charge_type',               COUNT(*) FROM charge_type
UNION ALL SELECT 'merchant',                  COUNT(*) FROM merchant
UNION ALL SELECT 'merchant_payout_account',   COUNT(*) FROM merchant_payout_account
UNION ALL SELECT 'merchant_service',          COUNT(*) FROM merchant_service
UNION ALL SELECT 'merchant_service_charge',   COUNT(*) FROM merchant_service_charge
UNION ALL SELECT 'merchant_webhook_endpoint', COUNT(*) FROM merchant_webhook_endpoint;

SELECT m.id AS merchant_id, m.organisation_id, m.trading_name, a.account_type, a.identifier AS payout_account
FROM merchant m
JOIN merchant_payout_account x ON x.merchant_id = m.id
JOIN payout_account a ON a.id = x.payout_account_id
WHERE m.merchant_code = N'BUYSIMU';
