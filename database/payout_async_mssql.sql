-- Columns for asynchronous API payouts. Apply BEFORE deploying: the service reads them at startup.
-- Safe to run more than once. Existing rows get no next_attempt_at, so they are never sent.
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
GO
IF COL_LENGTH(N'dbo.payout_attempt', N'next_attempt_at') IS NULL
    ALTER TABLE dbo.payout_attempt ADD next_attempt_at datetime2(3) NULL;
IF COL_LENGTH(N'dbo.payout_attempt', N'first_failed_at') IS NULL
    ALTER TABLE dbo.payout_attempt ADD first_failed_at datetime2(3) NULL;
IF COL_LENGTH(N'dbo.payout_attempt', N'try_count') IS NULL
    ALTER TABLE dbo.payout_attempt ADD try_count int NOT NULL CONSTRAINT df_payout_attempt_try_count DEFAULT (0);
GO
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_payout_attempt_due'
               AND object_id = OBJECT_ID(N'dbo.payout_attempt'))
    CREATE INDEX ix_payout_attempt_due ON dbo.payout_attempt (state, next_attempt_at)
        WHERE next_attempt_at IS NOT NULL;
GO
