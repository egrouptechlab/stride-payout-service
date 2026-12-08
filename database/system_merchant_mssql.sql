-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- Marks which merchant Finance's system payouts (suspense reversals and merchant refunds, sent with no
-- merchant headers) are sent as. Finance sets the two charge flags: a reversal sends applySystemCharges=false
-- and applyProviderCharges=false; a merchant refund applySystemCharges=false and applyProviderCharges=true.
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
