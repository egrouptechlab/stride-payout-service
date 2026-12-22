-- Adds the I&M Bank provider and one KES source account, for a database not built from seed.sql or
-- seed_config_mssql.sql (both already seed them). Safe to run more than once.
-- Set the account number first; it must equal IMBANK_SOURCE_ACCOUNT.
-- Merchants still need a merchant_payout_account row for this account.
SET XACT_ABORT ON;
BEGIN TRANSACTION;

DECLARE @account_number nvarchar(40) = N'REPLACE_WITH_SOURCE_ACCOUNT';
IF @account_number = N'REPLACE_WITH_SOURCE_ACCOUNT'
    THROW 50001, 'Set @account_number before running this script.', 1;

IF NOT EXISTS (SELECT 1 FROM payment_provider WHERE code = N'IM_KE')
    INSERT INTO payment_provider (code, name, provider_type, country_id, status, status_description)
    SELECT N'IM_KE', N'I&M Bank', N'BANK', c.id, N'ACTIVE', N'Available for dispatch'
    FROM country c WHERE c.country_code = N'KE';

IF NOT EXISTS (SELECT 1 FROM payout_account a JOIN payment_provider p ON p.id = a.payment_provider_id
               WHERE p.code = N'IM_KE' AND a.identifier = @account_number)
    INSERT INTO payout_account (payment_provider_id, account_type, identifier, name, currency_id, bank_id,
                                status, status_description)
    SELECT p.id, N'BANK_ACCOUNT', @account_number, N'I&M disbursement account', c.id, b.id,
           N'ACTIVE', N'Available to fund payouts'
    FROM payment_provider p
    JOIN currency c ON c.currency_code = N'KES'
    JOIN bank b ON b.bank_code = N'57' AND b.country_id = p.country_id
    WHERE p.code = N'IM_KE';

IF NOT EXISTS (SELECT 1 FROM payout_account a JOIN payment_provider p ON p.id = a.payment_provider_id
               WHERE p.code = N'IM_KE' AND a.identifier = @account_number)
    THROW 50002, 'I&M account not created: check the KE country, KES currency and bank 57 rows.', 1;

COMMIT TRANSACTION;
