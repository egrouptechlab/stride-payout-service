-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- What a payment provider charges for each kind of send (PAYOUT, REFUND, REVERSAL), priced from a fee plan
-- and recorded against a charge_type of the new category PROVIDER. Idempotent: safe to re-run.
USE [payout];
GO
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
