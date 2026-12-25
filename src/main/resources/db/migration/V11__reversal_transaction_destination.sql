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
-- A reversal to its original transaction saves destination_type TRANSACTION with delivery_method MOBILE_MONEY.
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints
               WHERE parent_object_id = OBJECT_ID(N'dbo.payout_request')
                 AND name = N'ck_payout_delivery_method' AND definition LIKE N'%TRANSACTION%')
BEGIN
    IF EXISTS (SELECT 1 FROM sys.check_constraints
               WHERE parent_object_id = OBJECT_ID(N'dbo.payout_request') AND name = N'ck_payout_delivery_method')
        ALTER TABLE dbo.payout_request DROP CONSTRAINT ck_payout_delivery_method;
    ALTER TABLE dbo.payout_request WITH CHECK ADD CONSTRAINT ck_payout_delivery_method CHECK (
        delivery_method IS NULL
        OR (destination_type IN (N'MOBILE_MONEY', N'TRANSACTION') AND delivery_method = N'MOBILE_MONEY')
        OR (destination_type IN (N'TILL', N'PAYBILL') AND delivery_method = N'B2B')
        OR (destination_type = N'BANK_ACCOUNT' AND delivery_method IN (N'PESALINK', N'RTGS')));
END;
GO
