/*
 * Payout Service — base configuration seed (SQL Server, database [payout]).
 *
 * Loads the global configuration rows that must exist before any merchant can pay out:
 *
 *   currency → country → bank → payment_provider (SAF_KE, IM_KE)
 *     → payout_account (mobile: M-Pesa B2C shortcode; bank: I&M account)
 *   fee_plan → fee_plan_tier → charge_type
 *   merchant (one dev merchant, Buysimu — the organisation the Identity and Collection seeds use)
 *     → merchant_payout_account (Buysimu ↔ both payout accounts)
 *     → merchant_service (MOBILE_MONEY, BANK_TRANSFER) → merchant_service_charge (PLATFORM_FEE)
 *     → merchant_webhook_endpoint (Buysimu, PAYOUTS)
 *
 * NOT seeded: other merchants (merchant sync), the system merchant, and all transactional tables.
 *
 * Run against a database whose schema is already in place. Safe to re-run: every insert skips a
 * row whose id or natural key already exists, so existing data is never overwritten. currency and
 * country keep the Identity ids (they are not IDENTITY columns); every other table gets its id
 * from IDENTITY and is looked up by its code, so the script also runs cleanly on a database
 * loaded from the sample dump.
 *
 * Buysimu's organisation id is read from the local identity database ([identity], on this same
 * instance), where stride-identity-service/database/seed.sql created it as PVT-SEED0001: run that first.
 */
SET NOCOUNT ON;
SET XACT_ABORT ON;
/* Required for filtered/unique indexes (merchant_code etc.); sqlcmd defaults QUOTED_IDENTIFIER off. */
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;

/* Must equal DARAJA_B2C_SHORTCODE (stride-payout-service config, paybills.payout1.shortcode),
 * or every M-Pesa payout fails with "payout source does not match Daraja shortcode".
 * 600000 is the Daraja sandbox B2C shortcode. */
DECLARE @b2c_shortcode nvarchar(40) = N'600000';
/* Must equal IMBANK_SOURCE_ACCOUNT, or every I&M payout is refused. */
DECLARE @imbank_account nvarchar(40) = N'00102824131850';

/* Buysimu, as Identity numbered it. Every merchant row below hangs off this organisation. */
DECLARE @organisation_id bigint = (SELECT id FROM [identity].dbo.organisation
                                   WHERE registration_number = N'PVT-SEED0001');
IF @organisation_id IS NULL
    THROW 50010, N'[identity] has no organisation PVT-SEED0001 (Buysimu). Run stride-identity-service/database/seed.sql against it first.', 1;

BEGIN TRANSACTION;

/* ---------------------------------------------------------------- currency */
INSERT INTO currency (id, currency_code, numeric_code, name, is_deleted)
SELECT v.id, v.currency_code, v.numeric_code, v.name, v.is_deleted
FROM (VALUES
    (1,  N'KES', N'404', N'Kenyan Shilling',      0),
    (2,  N'UGX', N'800', N'Ugandan Shilling',     0),
    (3,  N'TZS', N'834', N'Tanzanian Shilling',   0),
    (4,  N'RWF', N'646', N'Rwandan Franc',        0),
    (5,  N'BIF', N'108', N'Burundian Franc',      0),
    (6,  N'SSP', N'728', N'South Sudanese Pound', 0),
    (7,  N'CDF', N'976', N'Congolese Franc',      0),
    (8,  N'SOS', N'706', N'Somali Shilling',      0),
    (9,  N'USD', N'840', N'US Dollar',            0),
    (10, N'EUR', N'978', N'Euro',                 0),
    (11, N'GBP', N'826', N'Pound Sterling',       0)
) AS v (id, currency_code, numeric_code, name, is_deleted)
WHERE NOT EXISTS (SELECT 1 FROM currency c
                  WHERE c.id = v.id OR c.currency_code = v.currency_code OR c.numeric_code = v.numeric_code);

/* ----------------------------------------------------------------- country */
/* currency_id is resolved by currency_code, so a database whose currency ids differ still links
 * each country to the right currency. */
INSERT INTO country (id, country_code, alpha3_code, numeric_code, name, currency_id, dial_code,
                     national_number_length, is_enabled, is_deleted)
SELECT v.id, v.country_code, v.alpha3_code, v.numeric_code, v.name, cur.id, v.dial_code,
       v.national_number_length, v.is_enabled, v.is_deleted
FROM (VALUES
    (1, N'KE', N'KEN', N'404', N'Kenya',       N'KES', N'254', 9, 1, 0),
    (2, N'UG', N'UGA', N'800', N'Uganda',      N'UGX', N'256', 9, 0, 0),
    (3, N'TZ', N'TZA', N'834', N'Tanzania',    N'TZS', N'255', 9, 0, 0),
    (4, N'RW', N'RWA', N'646', N'Rwanda',      N'RWF', N'250', 9, 0, 0),
    (5, N'BI', N'BDI', N'108', N'Burundi',     N'BIF', N'257', 8, 0, 0),
    (6, N'SS', N'SSD', N'728', N'South Sudan', N'SSP', N'211', 9, 0, 0),
    (7, N'CD', N'COD', N'180', N'DR Congo',    N'CDF', N'243', 9, 0, 0),
    (8, N'SO', N'SOM', N'706', N'Somalia',     N'SOS', N'252', 9, 0, 0)
) AS v (id, country_code, alpha3_code, numeric_code, name, currency_code, dial_code,
        national_number_length, is_enabled, is_deleted)
JOIN currency cur ON cur.currency_code = v.currency_code
WHERE NOT EXISTS (SELECT 1 FROM country c
                  WHERE c.id = v.id OR c.country_code = v.country_code
                     OR c.alpha3_code = v.alpha3_code OR c.numeric_code = v.numeric_code);

/* -------------------------------------------------------------------- bank */
/* Kenyan bank catalog, keyed on (country_id, bank_code), matching uq_bank_code. Bank 57 (I&M) is
 * the bank payout account's bank; bank_code is what a BANK_ACCOUNT payout request sends. */
INSERT INTO bank (country_id, bank_code, name, swift_bic, status)
SELECT c.id, v.bank_code, v.name, v.swift_bic, N'ACTIVE'
FROM (VALUES
    (N'01', N'KCB Bank Kenya',                N'KCBLKENX'),
    (N'02', N'Standard Chartered Bank Kenya', N'SCBLKENX'),
    (N'03', N'Absa Bank Kenya',               N'BARCKENX'),
    (N'07', N'NCBA Bank Kenya',               N'CBAFKENX'),
    (N'11', N'Co-operative Bank of Kenya',    N'KCOOKENA'),
    (N'31', N'Stanbic Bank Kenya',            N'SBICKENX'),
    (N'57', N'I&M Bank',                      N'IMBLKENA'),
    (N'63', N'Diamond Trust Bank Kenya',      N'DTKEKENA'),
    (N'68', N'Equity Bank Kenya',             N'EQBLKENA'),
    (N'70', N'Family Bank',                   N'FABLKENA')
) AS v (bank_code, name, swift_bic)
JOIN country c ON c.country_code = N'KE'
WHERE NOT EXISTS (SELECT 1 FROM bank b WHERE b.country_id = c.id AND b.bank_code = v.bank_code);

/* -------------------------------------------------------- payment_provider */
/* One provider per payout account: SAF_KE and IM_KE are the codes the Daraja B2C and I&M handlers
 * register under. */
INSERT INTO payment_provider (code, name, provider_type, country_id, status, status_description)
SELECT v.code, v.name, v.provider_type, c.id, N'ACTIVE', N'Available for dispatch'
FROM (VALUES
    (N'SAF_KE', N'Safaricom M-Pesa', N'MOBILE_MONEY'),
    (N'IM_KE',  N'I&M Bank',         N'BANK')
) AS v (code, name, provider_type)
JOIN country c ON c.country_code = N'KE'
WHERE NOT EXISTS (SELECT 1 FROM payment_provider p WHERE p.code = v.code);

/* ---------------------------------------------------------- payout_account */
/* The two accounts the dev merchant pays out from: mobile (M-Pesa B2C float) and bank (I&M, bank 57).
 * Keyed on (payment_provider_id, identifier), matching uq_payout_account_identifier.
 * status_description matches PayoutAccountStatus.ACTIVE.description(). */
INSERT INTO payout_account (payment_provider_id, account_type, identifier, name, currency_id, bank_id,
                            credential_ref, low_balance_threshold, status, status_description,
                            created_by, updated_by)
SELECT p.id, v.account_type, v.identifier, v.name, cur.id, b.id,
       NULL, 0.00, N'ACTIVE', N'Available to fund payouts', NULL, NULL
FROM (VALUES
    (1, N'SAF_KE', N'B2C_SHORTCODE', @b2c_shortcode,  N'M-Pesa B2C float',         NULL),
    (2, N'IM_KE',  N'BANK_ACCOUNT',  @imbank_account, N'I&M disbursement account', N'57')
) AS v (ord, provider_code, account_type, identifier, name, bank_code)
JOIN payment_provider p ON p.code = v.provider_code
JOIN currency cur       ON cur.currency_code = N'KES'
LEFT JOIN bank b        ON b.bank_code = v.bank_code AND b.country_id = p.country_id
WHERE NOT EXISTS (SELECT 1 FROM payout_account a
                  WHERE a.payment_provider_id = p.id AND a.identifier = v.identifier)
ORDER BY v.ord;

/* ---------------------------------------------------------------- fee_plan */
/* status_description matches FeePlanStatus.ACTIVE.description() in the Java enum. */
INSERT INTO fee_plan (code, name, currency_id, status, status_description)
SELECT v.code, v.name, cur.id, N'ACTIVE', N'Available for new charge assignments'
FROM (VALUES
    (N'B2C_MOBILE_STD_2026', N'Mobile money B2C - standard 2026'),
    (N'BANK_STD_2026',       N'Bank transfer - 0.5% (min 50, max 500)')
) AS v (code, name)
JOIN currency cur ON cur.currency_code = N'KES'
WHERE NOT EXISTS (SELECT 1 FROM fee_plan f WHERE f.code = v.code);

/* ----------------------------------------------------------- fee_plan_tier */
/* Keyed on (fee_plan_id, min_amount), matching uq_fee_plan_tier_start. Bands must cover every
 * amount the services allow: a payout whose amount matches no tier is refused. B2C bands run
 * 1–250,000 (MOBILE_MONEY max); the bank plan is one open-ended percentage tier. */
INSERT INTO fee_plan_tier (fee_plan_id, fee_type, min_amount, max_amount, fixed_fee, fee_percent,
                           min_fee, max_fee)
SELECT f.id, v.fee_type, v.min_amount, v.max_amount, v.fixed_fee, v.fee_percent, v.min_fee, v.max_fee
FROM (VALUES
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS',     1.00,   1000.00, 15.00, 0.00,  0.00,   NULL),
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS',  1001.00,  10000.00, 25.00, 0.00,  0.00,   NULL),
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS', 10001.00,  50000.00, 30.00, 0.00,  0.00,   NULL),
    (N'B2C_MOBILE_STD_2026', N'FLAT_BANDS', 50001.00, 250000.00, 35.00, 0.00,  0.00,   NULL),
    (N'BANK_STD_2026',       N'PERCENT',        1.00,      NULL,  0.00, 0.50, 50.00, 500.00)
) AS v (fee_plan_code, fee_type, min_amount, max_amount, fixed_fee, fee_percent, min_fee, max_fee)
JOIN fee_plan f ON f.code = v.fee_plan_code
WHERE NOT EXISTS (SELECT 1 FROM fee_plan_tier t
                  WHERE t.fee_plan_id = f.id AND t.min_amount = v.min_amount);

/* ------------------------------------------------------------- charge_type */
/* Not mandatory: it applies only where a merchant_service_charge assigns it. */
INSERT INTO charge_type (code, name, category, ledger_account_code, calculation_base,
                         base_charge_type_id, is_mandatory, default_fee_plan_id, default_paid_by,
                         sort_order, status)
SELECT v.code, v.name, v.category, v.ledger_account_code, v.calculation_base,
       NULL, v.is_mandatory, NULL, v.default_paid_by, v.sort_order, N'ACTIVE'
FROM (VALUES
    (N'PLATFORM_FEE', N'Platform processing fee', N'REVENUE', N'FEE_REVENUE', N'AMOUNT', 0, N'MERCHANT', 10)
) AS v (code, name, category, ledger_account_code, calculation_base, is_mandatory, default_paid_by, sort_order)
WHERE NOT EXISTS (SELECT 1 FROM charge_type t WHERE t.code = v.code);

/* ------------------------------------------------- merchant (one, for dev) */
/* Buysimu, the same organisation as the Identity and Collection seeds. Merchants normally arrive
 * through the merchant sync, which matches on organisation_id — a later sync updates this row
 * instead of creating a second one. Only identity_status ACTIVE may pay out. */
INSERT INTO merchant (organisation_id, trading_name, email, country_id, identity_status,
                      merchant_code, industry_mcc, is_deleted)
SELECT v.organisation_id, v.trading_name, v.email, c.id, v.identity_status,
       v.merchant_code, v.industry_mcc, 0
FROM (VALUES
    (@organisation_id, N'Buysimu', N'info@buysimu.example', N'ACTIVE', N'BUYSIMU', NULL)
) AS v (organisation_id, trading_name, email, identity_status, merchant_code, industry_mcc)
JOIN country c ON c.country_code = N'KE'
WHERE NOT EXISTS (SELECT 1 FROM merchant m
                  WHERE m.organisation_id = v.organisation_id OR m.merchant_code = v.merchant_code);

IF NOT EXISTS (SELECT 1 FROM merchant WHERE organisation_id = @organisation_id)
    PRINT N'WARNING: merchant_code BUYSIMU already belongs to another organisation; Buysimu '
        + N'and its payout accounts, services, charges and webhook were NOT seeded.';

/* ------------------------------------------------ merchant_payout_account */
/* Buysimu may pay out from both seeded accounts. status_description matches
 * ActiveStatus.ACTIVE.description(). */
INSERT INTO merchant_payout_account (merchant_id, payout_account_id, status, status_description,
                                     created_by, updated_by)
SELECT m.id, a.id, N'ACTIVE', N'In use', NULL, NULL
FROM merchant m
CROSS JOIN payout_account a
JOIN payment_provider p ON p.id = a.payment_provider_id
WHERE m.organisation_id = @organisation_id
  AND (   (p.code = N'SAF_KE' AND a.identifier = @b2c_shortcode)
       OR (p.code = N'IM_KE'  AND a.identifier = @imbank_account))
  AND NOT EXISTS (SELECT 1 FROM merchant_payout_account x
                  WHERE x.merchant_id = m.id AND x.payout_account_id = a.id);

/* ------------------------------------------------------- merchant_service */
/* Keyed on (merchant_id, service_code), matching uq_merchant_service_code. approval_threshold
 * NULL = no approval step (0 would hold every payout for approval). Limits must satisfy
 * min >= 1, max >= min, daily_limit >= max. */
INSERT INTO merchant_service (merchant_id, service_code, min_amount, max_amount, daily_limit,
                              approval_threshold, status, status_description, created_by, updated_by)
SELECT m.id, v.service_code, v.min_amount, v.max_amount, v.daily_limit,
       NULL, N'ACTIVE', N'Accepting new payouts', NULL, NULL
FROM (VALUES
    (1, N'MOBILE_MONEY',   10.00,  250000.00,  3000000.00),
    (2, N'BANK_TRANSFER', 100.00, 5000000.00, 10000000.00)
) AS v (ord, service_code, min_amount, max_amount, daily_limit)
JOIN merchant m ON m.organisation_id = @organisation_id
WHERE NOT EXISTS (SELECT 1 FROM merchant_service s
                  WHERE s.merchant_id = m.id AND s.service_code = v.service_code)
ORDER BY v.ord;

/* ------------------------------------------------ merchant_service_charge */
/* PLATFORM_FEE on each service, paid by the merchant (added to the merchant debit). Keyed on
 * (merchant_service_id, charge_type_id, effective_from), matching uq_msc_start. */
INSERT INTO merchant_service_charge (merchant_service_id, charge_type_id, fee_plan_id, paid_by,
                                     payee_ref, effective_from, effective_to, created_by, updated_by)
SELECT s.id, ct.id, fp.id, v.paid_by, NULL, v.effective_from, NULL, NULL, NULL
FROM (VALUES
    (1, N'MOBILE_MONEY',  N'PLATFORM_FEE', N'B2C_MOBILE_STD_2026', N'MERCHANT', CAST('2026-01-01T00:00:00' AS datetime2(3))),
    (2, N'BANK_TRANSFER', N'PLATFORM_FEE', N'BANK_STD_2026',       N'MERCHANT', CAST('2026-01-01T00:00:00' AS datetime2(3)))
) AS v (ord, service_code, charge_type_code, fee_plan_code, paid_by, effective_from)
JOIN merchant m          ON m.organisation_id = @organisation_id
JOIN merchant_service s  ON s.merchant_id = m.id AND s.service_code = v.service_code
JOIN charge_type ct      ON ct.code = v.charge_type_code
JOIN fee_plan fp         ON fp.code = v.fee_plan_code
WHERE NOT EXISTS (SELECT 1 FROM merchant_service_charge x
                  WHERE x.merchant_service_id = s.id AND x.charge_type_id = ct.id
                    AND x.effective_from = v.effective_from)
ORDER BY v.ord;

/* ---------------------------------------------- merchant_webhook_endpoint */
/* Where Buysimu's PAYOUTS webhooks are delivered. Keyed on (merchant_id, event_group), matching
 * uq_merchant_webhook_endpoint; the URL must be https. buysimu.example does not resolve — point
 * this at a real receiver (e.g. a webhook.site URL) to see deliveries succeed in dev. */
INSERT INTO merchant_webhook_endpoint (merchant_id, event_group, url, signing_secret_ref, status,
                                       created_by, updated_by)
SELECT m.id, v.event_group, v.url, NULL, N'ACTIVE', NULL, NULL
FROM (VALUES
    (N'PAYOUTS', N'https://buysimu.example/payouts/cb')
) AS v (event_group, url)
JOIN merchant m ON m.organisation_id = @organisation_id
WHERE NOT EXISTS (SELECT 1 FROM merchant_webhook_endpoint e
                  WHERE e.merchant_id = m.id AND e.event_group = v.event_group);

COMMIT TRANSACTION;

/* Summary */
SELECT 'currency' AS tbl, COUNT(*) AS rows FROM currency
UNION ALL SELECT 'country',                   COUNT(*) FROM country
UNION ALL SELECT 'bank',                      COUNT(*) FROM bank
UNION ALL SELECT 'payment_provider',          COUNT(*) FROM payment_provider
UNION ALL SELECT 'payout_account',            COUNT(*) FROM payout_account
UNION ALL SELECT 'fee_plan',                  COUNT(*) FROM fee_plan
UNION ALL SELECT 'fee_plan_tier',             COUNT(*) FROM fee_plan_tier
UNION ALL SELECT 'charge_type',               COUNT(*) FROM charge_type
UNION ALL SELECT 'merchant',                  COUNT(*) FROM merchant
UNION ALL SELECT 'merchant_payout_account',   COUNT(*) FROM merchant_payout_account
UNION ALL SELECT 'merchant_service',          COUNT(*) FROM merchant_service
UNION ALL SELECT 'merchant_service_charge',   COUNT(*) FROM merchant_service_charge
UNION ALL SELECT 'merchant_webhook_endpoint', COUNT(*) FROM merchant_webhook_endpoint;
