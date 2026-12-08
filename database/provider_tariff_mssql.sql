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
        EXEC (N'ALTER TABLE dbo.charge_type DROP CONSTRAINT ' + QUOTENAME(@existing));
    ALTER TABLE dbo.charge_type ADD CONSTRAINT ck_charge_type_category
        CHECK (category IN (N'REVENUE', N'PASS_THROUGH', N'PAYABLE', N'PROVIDER'));
END
GO

-- 2. provider_tariff. payment_provider_id, charge_type_id and fee_plan_id take the type of the id they reference, so the foreign key is valid
--    whether those columns are smallint or bigint.
IF OBJECT_ID(N'dbo.provider_tariff', N'U') IS NULL
BEGIN
    DECLARE @chargeTypeIdType nvarchar(20) = (
        SELECT t.name FROM sys.columns c JOIN sys.types t ON t.user_type_id = c.user_type_id
        WHERE c.object_id = OBJECT_ID(N'dbo.charge_type') AND c.name = N'id');
    DECLARE @providerIdType nvarchar(20) = (
        SELECT t.name FROM sys.columns c JOIN sys.types t ON t.user_type_id = c.user_type_id
        WHERE c.object_id = OBJECT_ID(N'dbo.payment_provider') AND c.name = N'id');
    DECLARE @feePlanIdType nvarchar(20) = (
        SELECT t.name FROM sys.columns c JOIN sys.types t ON t.user_type_id = c.user_type_id
        WHERE c.object_id = OBJECT_ID(N'dbo.fee_plan') AND c.name = N'id');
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
