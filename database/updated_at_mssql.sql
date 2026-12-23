-- Apply once to each existing SQL Server payout database. Flyway remains disabled.
-- Every table has both created_at and updated_at. This adds updated_at (and created_at, if missing) to the
-- tables that lacked it, so each maps to BaseEntity or, for country and currency, to their own two timestamps:
--   country, currency, payout_charge, merchant_webhook_attempt, provider_payout_callback,
--   provider_inbound_message, provider_outbound_call, payout_outbox_event.
-- Existing rows get updated_at = created_at.
-- Run it BEFORE deploying the build that maps these columns: that build writes and reads updated_at on all
-- of them, and without it every payout, callback, webhook attempt and outbox write fails.
-- No USE statement: connect to the intended payout database first (payout, payout_dev, ...). It stops before
-- changing anything if that database has no charge_type table. A listed table that does not exist yet is
-- skipped with a message.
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

    DECLARE @tables TABLE (name sysname NOT NULL);
    INSERT INTO @tables (name) VALUES
        (N'country'),
        (N'currency'),
        (N'payout_charge'),
        (N'merchant_webhook_attempt'),
        (N'provider_payout_callback'),
        (N'provider_inbound_message'),
        (N'provider_outbound_call'),
        (N'payout_outbox_event');

    DECLARE @table sysname, @sql nvarchar(max);
    DECLARE table_cursor CURSOR LOCAL FAST_FORWARD FOR SELECT name FROM @tables;
    OPEN table_cursor;
    FETCH NEXT FROM table_cursor INTO @table;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        IF OBJECT_ID(N'dbo.' + @table, N'U') IS NULL
            PRINT N'updated_at: dbo.' + @table + N' not found, skipped (apply the patch that creates it, then re-run).';
        ELSE
        BEGIN
            IF COL_LENGTH(N'dbo.' + @table, N'created_at') IS NULL
            BEGIN
                SET @sql = N'ALTER TABLE dbo.' + QUOTENAME(@table) + N' ADD created_at datetime2(3) NOT NULL '
                    + N'CONSTRAINT ' + QUOTENAME(N'df_' + @table + N'_created') + N' DEFAULT SYSUTCDATETIME();';
                EXEC sys.sp_executesql @sql;
            END;
            IF COL_LENGTH(N'dbo.' + @table, N'updated_at') IS NULL
            BEGIN
                SET @sql = N'ALTER TABLE dbo.' + QUOTENAME(@table) + N' ADD updated_at datetime2(3) NOT NULL '
                    + N'CONSTRAINT ' + QUOTENAME(N'df_' + @table + N'_updated') + N' DEFAULT SYSUTCDATETIME();';
                EXEC sys.sp_executesql @sql;
                -- No row has a recorded change, so each existing row was last touched when it was created.
                SET @sql = N'UPDATE dbo.' + QUOTENAME(@table) + N' SET updated_at = created_at;';
                EXEC sys.sp_executesql @sql;
            END;
        END;
        FETCH NEXT FROM table_cursor INTO @table;
    END;
    CLOSE table_cursor;
    DEALLOCATE table_cursor;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

PRINT N'updated_at: OK';
GO
