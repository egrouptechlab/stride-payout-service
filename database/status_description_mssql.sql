-- Apply once to each existing SQL Server payout database. Flyway remains disabled.
-- Gives every table with a status a nullable status_description, so each maps to StatusEntity.
-- Run it BEFORE deploying the build with the status enums (7f6430b and later): that build reads the column on
-- charge_type, bank, merchant_webhook_endpoint and provider_tariff, and without it every quote, payout and
-- configuration read of those tables answers 500.
-- No USE statement: connect to the intended payout database first (payout, payout_dev, ...). It stops before
-- changing anything if that database has no charge_type table.
-- Safe to run more than once: each step checks whether it is already done. Everything happens in one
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
    IF OBJECT_ID(N'dbo.charge_type', N'U') IS NULL
        THROW 50001, 'dbo.charge_type not found: connect to the payout database before running this script.', 1;

    BEGIN TRANSACTION;

    IF COL_LENGTH(N'dbo.bank', N'status_description') IS NULL
        ALTER TABLE dbo.bank ADD status_description nvarchar(255) NULL;

    IF COL_LENGTH(N'dbo.charge_type', N'status_description') IS NULL
        ALTER TABLE dbo.charge_type ADD status_description nvarchar(255) NULL;

    IF COL_LENGTH(N'dbo.merchant_webhook_endpoint', N'status_description') IS NULL
        ALTER TABLE dbo.merchant_webhook_endpoint ADD status_description nvarchar(255) NULL;

    -- provider_tariff exists only where database/provider_tariff_mssql.sql has been applied.
    IF OBJECT_ID(N'dbo.provider_tariff', N'U') IS NOT NULL
       AND COL_LENGTH(N'dbo.provider_tariff', N'status_description') IS NULL
        ALTER TABLE dbo.provider_tariff ADD status_description nvarchar(255) NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

PRINT N'status_description: OK';
GO
