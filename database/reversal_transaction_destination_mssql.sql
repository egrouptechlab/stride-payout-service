-- Apply once to each existing SQL Server payout database. Flyway remains disabled.
-- Lets ck_payout_delivery_method accept a reversal sent to its original transaction: a suspense reversal
-- has no recipient, so DarajaB2cMethodHandler saves destination_type TRANSACTION with delivery_method
-- MOBILE_MONEY (1e4d7f7). The old check allowed MOBILE_MONEY only with destination_type MOBILE_MONEY, so
-- every such reversal failed its insert with "conflicted with the CHECK constraint ck_payout_delivery_method"
-- and was refused before anything was saved or sent.
-- The rest of the rule is unchanged. Existing rows already pass the old rule, so WITH CHECK accepts them.
-- No USE statement: connect to the intended payout database first (payout, payout_dev, ...). It stops before
-- changing anything if that database has no payout_request table.
-- Safe to run more than once: it skips if the check already allows TRANSACTION. Everything happens in one
-- transaction, so an error changes nothing.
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
