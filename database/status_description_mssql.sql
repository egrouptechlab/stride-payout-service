-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
-- Gives every table with a status a nullable status_description, so each maps to StatusEntity.
USE [payout_dev];
GO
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
