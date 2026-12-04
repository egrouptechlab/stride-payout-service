-- Apply once to the existing SQL Server payout database. Flyway remains disabled.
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
IF COL_LENGTH(N'dbo.payout_request', N'payout_type') IS NULL
ALTER TABLE dbo.payout_request ADD payout_type nvarchar(20) NOT NULL
    CONSTRAINT df_payout_request_payout_type DEFAULT 'PAYOUT';
GO
