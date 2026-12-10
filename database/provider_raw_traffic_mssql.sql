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
