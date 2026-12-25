/*
 * PRODUCTION seed for the payout database. Run it THIRD of the four prod seeds:
 *   1. stride-identity-service/database/prod_seed_mssql.sql
 *   2. stride-collection-service/database/prod_seed_mssql.sql
 *   3. stride-payout-service/database/prod_seed_mssql.sql       (this file)
 *   4. stride-finance-service/database/prod_seed_mssql.sql
 * The runbook is stride-finance-service/docs/production-seed-runbook.md.
 *
 * Stride owns both payout accounts. Buysimu is allowed to pay out from them, and Finance's ledger keeps its
 * money apart: a Buysimu payout debits Buysimu's MERCHANT_AVAILABLE, which only Buysimu's confirmed collections
 * and top-ups (Collection's TOPUP service) fill.
 *
 * What it creates
 *   currency KES and country Kenya (switched on), with Identity's ids; bank I&M (57) only
 *   payment providers SAF_KE and IM_KE
 *   payout account 1 = M-Pesa B2C shortcode 4320889 (SAF_KE), payout account 2 = I&M account 00102824131850 (IM_KE)
 *   charge type PLATFORM_FEE, and fee plans B2C_MOBILE_STD_2026 (flat bands) and BANK_STD_2026 (0.5%, min 50, max 500)
 *   merchant 1 = Stride (organisation 1), THE SYSTEM MERCHANT (is_system = 1): both accounts, and the services
 *     REVERSAL, REFUND and PLATFORM_PAYMENT with no charge rows (Finance sends system payouts uncharged).
 *     Its one B2C account, 4320889, is also the paybill Collection collects into, so it serves suspense
 *     reversals (looked up by shortcode), refunds (exactly one active B2C_SHORTCODE account) and platform
 *     payments (Finance names 4320889 or 00102824131850).
 *   merchant 2 = Buysimu (organisation 2): both accounts, and the services MOBILE_MONEY and BANK_TRANSFER, each
 *     with PLATFORM_FEE paid by Buysimu
 *
 * NOT seeded: provider tariffs (Safaricom's and I&M's own fees: create them in the portal under
 * /config/provider-tariffs once Finance is live, deployment guide section 14), Buysimu's PAYOUTS webhook URL
 * (Buysimu's admin sets it in the merchant portal), and transactional tables.
 *
 * THE SHARED IDS. Fixed here and in the other prod seeds:
 *   organisation 1 = Stride, organisation 2 = Buysimu (Identity)
 *   merchant 1 = Stride, merchant 2 = Buysimu (this database; Finance's merchant_map names them)
 * Identity's currency and country ids are NOT fixed: copy the two values the Identity prod seed prints into
 * @KesCurrencyId and @KeCountryId below.
 *
 * The server's env must name the same accounts, or their payouts are refused:
 *   DARAJA_B2C_SHORTCODE=4320889 (with that shortcode's B2C initiator, credentials and callback URLs)
 *   IMBANK_SOURCE_ACCOUNT=00102824131850 (with the I&M API credentials, and app.providers.im-ke.enabled=true)
 * Suspense reversals also need app.providers.saf-ke.reversal-enabled=true with paybill 4320889 listed under
 * app.providers.saf-ke.paybills.
 *
 * Two switches gate new payouts, and both stay off until the Finance cutover:
 *   app.payout.merchant-creation.enabled           Buysimu's (every merchant but Stride's) payouts
 *   app.payout.platform-merchant-creation.enabled  Stride's reversals, refunds and platform payments; unset, it
 *                                                  follows merchant-creation.enabled
 * While the second is on, startup logs [Startup][PlatformMerchant] at ERROR if Stride's REVERSAL, REFUND or
 * PLATFORM_PAYMENT service below is missing or not ACTIVE.
 *
 * Run it after the base payout schema and every patch script in database/, connected to the production payout
 * database (there is no USE line). It can be run again: rows that already exist are left as they are.
 */
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
SET NOCOUNT ON;
SET XACT_ABORT ON;
GO
/* From the Identity prod seed's output. */
DECLARE @KesCurrencyId bigint = NULL;
DECLARE @KeCountryId   bigint = NULL;

/* Fixed across the prod seeds. */
DECLARE @StrideOrganisationId  bigint = 1;
DECLARE @BuysimuOrganisationId bigint = 2;
DECLARE @StrideMerchantId      bigint = 1;
DECLARE @BuysimuMerchantId     bigint = 2;
DECLARE @MpesaAccountId        bigint = 1;
DECLARE @BankAccountId         bigint = 2;
DECLARE @B2cShortcode          nvarchar(40) = N'4320889';
DECLARE @ImBankAccount         nvarchar(40) = N'00102824131850';

BEGIN TRY
    IF @KesCurrencyId IS NULL OR @KeCountryId IS NULL
        THROW 50000, N'Set @KesCurrencyId and @KeCountryId to the values the Identity prod seed printed.', 1;
    IF COL_LENGTH(N'dbo.merchant', N'is_system') IS NULL OR OBJECT_ID(N'dbo.provider_tariff', N'U') IS NULL
        THROW 50001, N'This payout database is missing patches (merchant.is_system, provider_tariff): apply every database/*_mssql.sql patch first.', 1;
    IF EXISTS (SELECT 1 FROM dbo.currency WHERE (id = @KesCurrencyId AND currency_code <> N'KES')
                                             OR (currency_code = N'KES' AND id <> @KesCurrencyId))
        THROW 50002, N'Currency KES is already here under a different id from Identity''s (or its id holds another currency).', 1;
    IF EXISTS (SELECT 1 FROM dbo.country WHERE (id = @KeCountryId AND country_code <> N'KE')
                                            OR (country_code = N'KE' AND id <> @KeCountryId))
        THROW 50003, N'Country KE is already here under a different id from Identity''s (or its id holds another country).', 1;
    IF EXISTS (SELECT 1 FROM dbo.merchant m
               JOIN (VALUES (@StrideMerchantId, @StrideOrganisationId), (@BuysimuMerchantId, @BuysimuOrganisationId)) AS v (id, org)
                 ON (m.id = v.id AND m.organisation_id <> v.org) OR (m.organisation_id = v.org AND m.id <> v.id))
        THROW 50004, N'Merchant 1 or 2 belongs to another organisation, or Stride or Buysimu is already here under another id.', 1;
    IF EXISTS (SELECT 1 FROM dbo.merchant WHERE is_system = 1 AND id <> @StrideMerchantId)
        THROW 50005, N'Another merchant is already the system merchant: only Stride (merchant 1) may be.', 1;
    IF EXISTS (SELECT 1 FROM dbo.payout_account a
               JOIN (VALUES (@MpesaAccountId, @B2cShortcode), (@BankAccountId, @ImBankAccount)) AS v (id, identifier)
                 ON (a.id = v.id AND a.identifier <> v.identifier) OR (a.identifier = v.identifier AND a.id <> v.id))
        THROW 50006, N'Payout account 1 or 2 holds another identifier, or 4320889 or 00102824131850 is already here under another id.', 1;

    BEGIN TRANSACTION;

    /* ------------------------------------------------------------------ currency and country */
    INSERT INTO dbo.currency (id, currency_code, numeric_code, name, is_deleted)
    SELECT @KesCurrencyId, N'KES', N'404', N'Kenyan shilling', 0
    WHERE NOT EXISTS (SELECT 1 FROM dbo.currency WHERE id = @KesCurrencyId);

    /* Enablement is Payout's own decision. */
    INSERT INTO dbo.country (id, country_code, alpha3_code, numeric_code, name, currency_id, dial_code,
                             national_number_length, is_enabled, is_deleted)
    SELECT @KeCountryId, N'KE', N'KEN', N'404', N'Kenya', @KesCurrencyId, N'254', 9, 1, 0
    WHERE NOT EXISTS (SELECT 1 FROM dbo.country WHERE id = @KeCountryId);
    UPDATE dbo.country SET is_enabled = 1 WHERE id = @KeCountryId AND is_enabled = 0;

    /* ------------------------------------------------------------------ banks */
    /* bank_code is what a BANK_ACCOUNT payout request sends. Only I&M (57), payout account 2's bank, for now:
       add other banks in prod when a payout needs them. */
    INSERT INTO dbo.bank (country_id, bank_code, name, swift_bic, status)
    SELECT @KeCountryId, v.bank_code, v.name, v.swift_bic, N'ACTIVE'
    FROM (VALUES
        (N'57', N'I&M Bank', N'IMBLKENA')
    ) AS v (bank_code, name, swift_bic)
    WHERE NOT EXISTS (SELECT 1 FROM dbo.bank b WHERE b.country_id = @KeCountryId AND b.bank_code = v.bank_code);

    /* ------------------------------------------------------------------ payment providers */
    /* SAF_KE and IM_KE are the codes the Daraja B2C and I&M handlers register under. */
    INSERT INTO dbo.payment_provider (code, name, provider_type, country_id, status, status_description)
    SELECT v.code, v.name, v.provider_type, @KeCountryId, N'ACTIVE', N'Available for dispatch'
    FROM (VALUES
        (N'SAF_KE', N'Safaricom M-Pesa', N'MOBILE_MONEY'),
        (N'IM_KE',  N'I&M Bank',         N'BANK')
    ) AS v (code, name, provider_type)
    WHERE NOT EXISTS (SELECT 1 FROM dbo.payment_provider p WHERE p.code = v.code);

    /* ------------------------------------------------------------------ Stride's payout accounts, ids 1 and 2 */
    SET IDENTITY_INSERT dbo.payout_account ON;
    INSERT INTO dbo.payout_account (id, payment_provider_id, account_type, identifier, name, currency_id, bank_id,
                                    credential_ref, low_balance_threshold, status, status_description,
                                    created_by, updated_by)
    SELECT v.id, p.id, v.account_type, v.identifier, v.name, @KesCurrencyId, b.id,
           NULL, 0.00, N'ACTIVE', N'Available to fund payouts', NULL, NULL
    FROM (VALUES
        (@MpesaAccountId, N'SAF_KE', N'B2C_SHORTCODE', @B2cShortcode,  N'Stride M-Pesa B2C ' + @B2cShortcode, NULL),
        (@BankAccountId,  N'IM_KE',  N'BANK_ACCOUNT',  @ImBankAccount, N'Stride I&M disbursement account',   N'57')
    ) AS v (id, provider_code, account_type, identifier, name, bank_code)
    JOIN dbo.payment_provider p ON p.code = v.provider_code
    LEFT JOIN dbo.bank b ON b.bank_code = v.bank_code AND b.country_id = @KeCountryId
    WHERE NOT EXISTS (SELECT 1 FROM dbo.payout_account a WHERE a.id = v.id);
    SET IDENTITY_INSERT dbo.payout_account OFF;

    /* ------------------------------------------------------------------ fee plans and their bands */
    /* A payout whose amount no band covers is refused. B2C bands run 1 to 250,000 (MOBILE_MONEY's max); the bank
     * plan is one open-ended percentage band. */
    INSERT INTO dbo.fee_plan (code, name, currency_id, status, status_description)
    SELECT v.code, v.name, @KesCurrencyId, N'ACTIVE', N'Available for new charge assignments'
    FROM (VALUES
        (N'B2C_MOBILE_STD_2026', N'Mobile money B2C - standard 2026'),
        (N'BANK_STD_2026',       N'Bank transfer - 0.5% (min 50, max 500)')
    ) AS v (code, name)
    WHERE NOT EXISTS (SELECT 1 FROM dbo.fee_plan f WHERE f.code = v.code);

    INSERT INTO dbo.fee_plan_tier (fee_plan_id, fee_type, min_amount, max_amount, fixed_fee, fee_percent, min_fee, max_fee)
    SELECT f.id, v.fee_type, v.min_amount, v.max_amount, v.fixed_fee, v.fee_percent, v.min_fee, v.max_fee
    FROM (VALUES
        (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS',     1.00,   1000.00, 15.00, 0.00,  0.00,   NULL),
        (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS',  1001.00,  10000.00, 25.00, 0.00,  0.00,   NULL),
        (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS', 10001.00,  50000.00, 30.00, 0.00,  0.00,   NULL),
        (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS', 50001.00, 250000.00, 35.00, 0.00,  0.00,   NULL),
        (N'BANK_STD_2026',       N'PERCENT',        1.00,      NULL,  0.00, 0.50, 50.00, 500.00)
    ) AS v (fee_plan_code, fee_type, min_amount, max_amount, fixed_fee, fee_percent, min_fee, max_fee)
    JOIN dbo.fee_plan f ON f.code = v.fee_plan_code
    WHERE NOT EXISTS (SELECT 1 FROM dbo.fee_plan_tier t WHERE t.fee_plan_id = f.id AND t.min_amount = v.min_amount);

    /* ------------------------------------------------------------------ charge type */
    /* Not mandatory: it applies only where a merchant_service_charge assigns it, so the system services are free. */
    INSERT INTO dbo.charge_type (code, name, category, ledger_account_code, calculation_base,
                                 base_charge_type_id, is_mandatory, default_fee_plan_id, default_paid_by,
                                 sort_order, status)
    SELECT N'PLATFORM_FEE', N'Platform processing fee', N'REVENUE', N'FEE_REVENUE', N'AMOUNT',
           NULL, 0, NULL, N'MERCHANT', 10, N'ACTIVE'
    WHERE NOT EXISTS (SELECT 1 FROM dbo.charge_type WHERE code = N'PLATFORM_FEE');

    /* ------------------------------------------------------------------ merchants 1 Stride (system) and 2 Buysimu */
    /* Identity may push Buysimu (PUT /internal/identity/merchants/2); that call finds the row by organisation_id
     * and updates it. Only identity_status ACTIVE may pay out. */
    SET IDENTITY_INSERT dbo.merchant ON;
    INSERT INTO dbo.merchant (id, organisation_id, trading_name, email, country_id, identity_status,
                              merchant_code, industry_mcc, is_system, is_deleted)
    SELECT v.id, v.org, v.trading_name, v.email, @KeCountryId, N'ACTIVE', v.merchant_code, NULL, v.is_system, 0
    FROM (VALUES
        (@StrideMerchantId,  @StrideOrganisationId,  N'Stride',  N'info@stride.example',  N'STRIDE',  1),
        (@BuysimuMerchantId, @BuysimuOrganisationId, N'Buysimu', N'info@buysimu.example', N'BUYSIMU', 0)
    ) AS v (id, org, trading_name, email, merchant_code, is_system)
    WHERE NOT EXISTS (SELECT 1 FROM dbo.merchant m WHERE m.id = v.id);
    SET IDENTITY_INSERT dbo.merchant OFF;

    /* Both merchants may use both accounts. Stride has exactly one active B2C_SHORTCODE account, as refunds need. */
    INSERT INTO dbo.merchant_payout_account (merchant_id, payout_account_id, status, status_description,
                                             created_by, updated_by)
    SELECT m.merchant_id, a.account_id, N'ACTIVE', N'In use', NULL, NULL
    FROM (VALUES (@StrideMerchantId), (@BuysimuMerchantId)) AS m (merchant_id)
    CROSS JOIN (VALUES (@MpesaAccountId), (@BankAccountId)) AS a (account_id)
    WHERE NOT EXISTS (SELECT 1 FROM dbo.merchant_payout_account x
                      WHERE x.merchant_id = m.merchant_id AND x.payout_account_id = a.account_id);

    /* ------------------------------------------------------------------ services */
    /* approval_threshold NULL = no approval step in Payout (Finance already runs maker-checker on system payouts;
     * Buysimu's checker approves its own). Limits must satisfy min >= 1, max >= min, daily_limit >= max. */
    INSERT INTO dbo.merchant_service (merchant_id, service_code, min_amount, max_amount, daily_limit,
                                      approval_threshold, status, status_description, created_by, updated_by)
    SELECT v.merchant_id, v.service_code, v.min_amount, v.max_amount, v.daily_limit,
           NULL, N'ACTIVE', N'Accepting new payouts', NULL, NULL
    FROM (VALUES
        (1, @StrideMerchantId,  N'REVERSAL',           1.00,  250000.00, 10000000.00),
        (2, @StrideMerchantId,  N'REFUND',             1.00,  250000.00, 10000000.00),
        (3, @StrideMerchantId,  N'PLATFORM_PAYMENT',   1.00, 5000000.00, 20000000.00),
        (4, @BuysimuMerchantId, N'MOBILE_MONEY',      10.00,  250000.00,  3000000.00),
        (5, @BuysimuMerchantId, N'BANK_TRANSFER',    100.00, 5000000.00, 10000000.00)
    ) AS v (ord, merchant_id, service_code, min_amount, max_amount, daily_limit)
    WHERE NOT EXISTS (SELECT 1 FROM dbo.merchant_service s
                      WHERE s.merchant_id = v.merchant_id AND s.service_code = v.service_code)
    ORDER BY v.ord;

    /* PLATFORM_FEE on Buysimu's two services, paid by Buysimu (added to its debit). Stride's services get none. */
    INSERT INTO dbo.merchant_service_charge (merchant_service_id, charge_type_id, fee_plan_id, paid_by,
                                             payee_ref, effective_from, effective_to, created_by, updated_by)
    SELECT s.id, ct.id, fp.id, N'MERCHANT', NULL, v.effective_from, NULL, NULL, NULL
    FROM (VALUES
        (N'MOBILE_MONEY',  N'B2C_MOBILE_STD_2026', CAST('2026-01-01T00:00:00' AS datetime2(3))),
        (N'BANK_TRANSFER', N'BANK_STD_2026',       CAST('2026-01-01T00:00:00' AS datetime2(3)))
    ) AS v (service_code, fee_plan_code, effective_from)
    JOIN dbo.merchant_service s ON s.merchant_id = @BuysimuMerchantId AND s.service_code = v.service_code
    JOIN dbo.charge_type ct     ON ct.code = N'PLATFORM_FEE'
    JOIN dbo.fee_plan fp        ON fp.code = v.fee_plan_code
    WHERE NOT EXISTS (SELECT 1 FROM dbo.merchant_service_charge x
                      WHERE x.merchant_service_id = s.id AND x.charge_type_id = ct.id
                        AND x.effective_from = v.effective_from);

    COMMIT TRANSACTION;
    PRINT N'Payout prod seed applied.';
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

SELECT m.id AS merchant_id, m.organisation_id, m.trading_name, m.is_system,
       a.id AS payout_account_id, a.account_type, a.identifier
FROM dbo.merchant m
JOIN dbo.merchant_payout_account x ON x.merchant_id = m.id
JOIN dbo.payout_account a ON a.id = x.payout_account_id
WHERE m.organisation_id IN (1, 2)
ORDER BY m.id, a.id;

SELECT m.trading_name, s.service_code, s.min_amount, s.max_amount, s.daily_limit, fp.code AS fee_plan
FROM dbo.merchant m
JOIN dbo.merchant_service s ON s.merchant_id = m.id
LEFT JOIN dbo.merchant_service_charge c ON c.merchant_service_id = s.id
LEFT JOIN dbo.fee_plan fp ON fp.id = c.fee_plan_id
WHERE m.organisation_id IN (1, 2)
ORDER BY m.id, s.id;
GO
