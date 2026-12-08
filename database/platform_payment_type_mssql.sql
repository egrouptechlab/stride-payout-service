-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- Adds the system payout type PLATFORM_PAYMENT: Finance pays a payee from an account of the system merchant,
-- sent with no merchant headers, applySystemCharges=false and applyProviderCharges=true (as REFUND is).
-- payout_request.payout_type (nvarchar(20)) has no check constraint, so only provider_tariff, whose
-- payout_type check lists the types, needs widening. Idempotent: safe to re-run, and a no-op where
-- provider_tariff_mssql.sql has not been applied yet (apply it first, then this).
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
