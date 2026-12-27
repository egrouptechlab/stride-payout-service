/*
 * Gives Buysimu the two merchant_service rows its real dev seed defines (database/seed.sql's
 * "merchant (Buysimu)" section), so a merchant-initiated payout has a serviceCode to pick -
 * PayoutRequestService.resolveCaller rejects one with none as "400 serviceCode is required".
 *
 * Resolves the merchant by trading_name, not merchant_code: per Merchant.java's own comment,
 * "Sync owns identity fields [trading_name included]; dashboard configuration owns only
 * merchantCode" - merchant_code is set per environment by whoever ran Collection/Payout's own
 * setup screen there (one sandbox had it as ACME, a from-scratch local seed gives BUYSIMU), so
 * matching on it breaks depending which environment you run this against. trading_name comes
 * from identity and is "Buysimu" everywhere.
 *
 * Standalone, NOT part of the seed files: run it yourself against whichever payout database backs
 * your sandbox, once Buysimu's own `merchant` row already exists there (confirmed via the portal's
 * Resync: Payout tab shows "Status in payout-service: Active" for Buysimu).
 *
 * Idempotent: inserts each row only if missing, undeletes/reactivates it if it was suspended or
 * closed, and changes nothing else. Scoped to Buysimu alone - it never touches another merchant's
 * services. Point this at your sandbox or local payout database, not production, unless you
 * genuinely mean to.
 */
SET NOCOUNT ON;
SET XACT_ABORT ON;
GO

BEGIN TRANSACTION;

IF (SELECT COUNT(*) FROM merchant WHERE trading_name = N'Buysimu' AND is_deleted = 0) > 1
    THROW 50002, N'More than one active merchant named Buysimu here - resolve by organisation_id instead.', 1;

DECLARE @merchant_id bigint = (SELECT id FROM merchant WHERE trading_name = N'Buysimu' AND is_deleted = 0);
IF @merchant_id IS NULL
    THROW 50001, N'No merchant named Buysimu here. Resync Buysimu to payout-service from the portal first.', 1;

/* min >= 1, max >= min, daily_limit >= max (the same constraints database/seed.sql's own
 * merchant_service insert satisfies for Buysimu). approval_threshold NULL = no approval step. */
DECLARE @service TABLE (service_code nvarchar(60), min_amount decimal(15,2), max_amount decimal(15,2),
                        daily_limit decimal(15,2));
INSERT INTO @service (service_code, min_amount, max_amount, daily_limit) VALUES
    (N'MOBILE_MONEY',   10.00,  250000.00,  3000000.00),
    (N'BANK_TRANSFER', 100.00, 5000000.00, 10000000.00);

MERGE merchant_service AS target
USING (SELECT @merchant_id AS merchant_id, service_code, min_amount, max_amount, daily_limit FROM @service) AS src
    ON target.merchant_id = src.merchant_id AND target.service_code = src.service_code
WHEN MATCHED AND target.status <> N'ACTIVE' THEN
    UPDATE SET status = N'ACTIVE', status_description = N'Accepting new payouts'
WHEN NOT MATCHED THEN
    INSERT (merchant_id, service_code, min_amount, max_amount, daily_limit, approval_threshold,
            status, status_description, created_by, updated_by)
    VALUES (src.merchant_id, src.service_code, src.min_amount, src.max_amount, src.daily_limit, NULL,
            N'ACTIVE', N'Accepting new payouts', NULL, NULL);

COMMIT TRANSACTION;
GO

/* Verify: both rows ACTIVE for Buysimu. */
SELECT ms.service_code, ms.min_amount, ms.max_amount, ms.daily_limit, ms.status
FROM merchant_service ms
JOIN merchant m ON m.id = ms.merchant_id
WHERE m.trading_name = N'Buysimu'
ORDER BY ms.service_code;
