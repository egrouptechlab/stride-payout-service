-- Baseline schema copied from the supplied payout dump; no data rows are seeded.
-- Webhook payout and batch foreign keys are deferred pending the payout domain.

-- Identity-owned currency reference data.
CREATE TABLE `currency` (
  `id` smallint unsigned NOT NULL COMMENT 'identity currency id (from the event payload)',
  `currency_code` char(3) NOT NULL,
  `numeric_code` char(3) NOT NULL,
  `name` varchar(60) NOT NULL,
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_currency_code` (`currency_code`),
  UNIQUE KEY `uq_currency_numeric` (`numeric_code`),
  CONSTRAINT `ck_currency_code` CHECK (regexp_like(`currency_code`,_utf8mb4'^[A-Z]{3}$',_utf8mb4'c')),
  CONSTRAINT `ck_currency_numeric` CHECK (regexp_like(`numeric_code`,_utf8mb4'^[0-9]{3}$'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Identity-owned country reference data.
CREATE TABLE `country` (
  `id` smallint unsigned NOT NULL COMMENT 'identity country id (from the event payload)',
  `country_code` char(2) NOT NULL,
  `alpha3_code` char(3) NOT NULL,
  `numeric_code` char(3) NOT NULL,
  `name` varchar(80) NOT NULL,
  `currency_id` smallint unsigned NOT NULL,
  `dial_code` varchar(4) NOT NULL,
  `national_number_length` tinyint unsigned NOT NULL,
  `is_enabled` tinyint(1) NOT NULL DEFAULT '0',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_country_code` (`country_code`),
  UNIQUE KEY `uq_country_alpha3` (`alpha3_code`),
  UNIQUE KEY `uq_country_numeric` (`numeric_code`),
  KEY `fk_country_currency` (`currency_id`),
  CONSTRAINT `fk_country_currency` FOREIGN KEY (`currency_id`) REFERENCES `currency` (`id`),
  CONSTRAINT `ck_country_alpha3` CHECK (regexp_like(`alpha3_code`,_utf8mb4'^[A-Z]{3}$',_utf8mb4'c')),
  CONSTRAINT `ck_country_code` CHECK (regexp_like(`country_code`,_utf8mb4'^[A-Z]{2}$',_utf8mb4'c')),
  CONSTRAINT `ck_country_dial_code` CHECK (regexp_like(`dial_code`,_utf8mb4'^[1-9][0-9]{0,3}$')),
  CONSTRAINT `ck_country_number_length` CHECK ((`national_number_length` between 4 and 12)),
  CONSTRAINT `ck_country_numeric` CHECK (regexp_like(`numeric_code`,_utf8mb4'^[0-9]{3}$'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Provider bank reference catalog.
CREATE TABLE `bank` (
  `id` int unsigned NOT NULL AUTO_INCREMENT,
  `country_id` smallint unsigned NOT NULL,
  `bank_code` varchar(11) NOT NULL,
  `name` varchar(120) NOT NULL,
  `swift_bic` varchar(11) DEFAULT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | DISABLED',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_bank_code` (`country_id`,`bank_code`),
  CONSTRAINT `fk_bank_country` FOREIGN KEY (`country_id`) REFERENCES `country` (`id`),
  CONSTRAINT `ck_bank_swift` CHECK (((`swift_bic` is null) or regexp_like(`swift_bic`,_utf8mb4'^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$',_utf8mb4'c')))
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Reusable charge rate plans.
CREATE TABLE `fee_plan` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `code` varchar(40) NOT NULL,
  `name` varchar(120) NOT NULL,
  `currency_id` smallint unsigned NOT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | INACTIVE | RETIRED',
  `status_description` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_fee_plan_code` (`code`),
  KEY `fk_fee_plan_currency` (`currency_id`),
  CONSTRAINT `fk_fee_plan_currency` FOREIGN KEY (`currency_id`) REFERENCES `currency` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Business and provider charge definitions.
CREATE TABLE `charge_type` (
  `id` smallint unsigned NOT NULL AUTO_INCREMENT,
  `code` varchar(40) NOT NULL COMMENT 'PLATFORM_FEE, EXCISE_DUTY, PARTNER_FEE ...',
  `name` varchar(120) NOT NULL,
  `category` varchar(20) NOT NULL COMMENT 'REVENUE (ours) | PASS_THROUGH (owed to government) | PAYABLE (owed to a partner)',
  `ledger_account_code` varchar(60) NOT NULL COMMENT 'ledger account the charge is credited to',
  `calculation_base` varchar(20) NOT NULL DEFAULT 'AMOUNT' COMMENT 'AMOUNT = on the payout amount, CHARGE = on another charge (e.g. excise duty on the fee)',
  `base_charge_type_id` smallint unsigned DEFAULT NULL COMMENT 'required when calculation_base = CHARGE',
  `is_mandatory` tinyint(1) NOT NULL DEFAULT '0' COMMENT '1 = applies to every payout using default_fee_plan_id unless a service overrides it',
  `default_fee_plan_id` bigint unsigned DEFAULT NULL,
  `default_paid_by` varchar(10) NOT NULL DEFAULT 'MERCHANT' COMMENT 'CUSTOMER | MERCHANT',
  `sort_order` smallint unsigned NOT NULL DEFAULT '100' COMMENT 'calculation order; base charges first',
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | INACTIVE',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_charge_type_code` (`code`),
  KEY `fk_charge_type_base` (`base_charge_type_id`),
  KEY `fk_charge_type_default_plan` (`default_fee_plan_id`),
  CONSTRAINT `fk_charge_type_base` FOREIGN KEY (`base_charge_type_id`) REFERENCES `charge_type` (`id`),
  CONSTRAINT `fk_charge_type_default_plan` FOREIGN KEY (`default_fee_plan_id`) REFERENCES `fee_plan` (`id`),
  CONSTRAINT `ck_charge_type_base` CHECK ((((`calculation_base` = _utf8mb4'AMOUNT') and (`base_charge_type_id` is null)) or ((`calculation_base` = _utf8mb4'CHARGE') and (`base_charge_type_id` is not null)))),
  CONSTRAINT `ck_charge_type_category` CHECK ((`category` in (_utf8mb4'REVENUE',_utf8mb4'PASS_THROUGH',_utf8mb4'PAYABLE'))),
  CONSTRAINT `ck_charge_type_mandatory` CHECK (((`is_mandatory` = 0) or (`default_fee_plan_id` is not null))),
  CONSTRAINT `ck_charge_type_paid_by` CHECK ((`default_paid_by` in (_utf8mb4'CUSTOMER',_utf8mb4'MERCHANT')))
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Amount bands and percentage rules for charge plans.
CREATE TABLE `fee_plan_tier` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `fee_plan_id` bigint unsigned NOT NULL,
  `min_amount` decimal(15,2) NOT NULL,
  `max_amount` decimal(15,2) DEFAULT NULL,
  `fixed_fee` decimal(15,2) NOT NULL DEFAULT '0.00',
  `fee_percent` decimal(5,2) NOT NULL DEFAULT '0.00',
  `min_fee` decimal(15,2) NOT NULL DEFAULT '0.00',
  `max_fee` decimal(15,2) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_fee_plan_tier_start` (`fee_plan_id`,`min_amount`),
  CONSTRAINT `fk_fee_plan_tier_plan` FOREIGN KEY (`fee_plan_id`) REFERENCES `fee_plan` (`id`),
  CONSTRAINT `ck_fee_plan_tier_caps` CHECK (((`max_fee` is null) or (`max_fee` >= `min_fee`))),
  CONSTRAINT `ck_fee_plan_tier_percent` CHECK ((`fee_percent` between 0 and 100)),
  CONSTRAINT `ck_fee_plan_tier_range` CHECK (((`max_amount` is null) or (`max_amount` >= `min_amount`))),
  CONSTRAINT `ck_fee_plan_tier_whole_money` CHECK (((`min_amount` = truncate(`min_amount`,0)) and (`min_amount` >= 0) and ((`max_amount` is null) or (`max_amount` = truncate(`max_amount`,0))) and (`fixed_fee` = truncate(`fixed_fee`,0)) and (`fixed_fee` >= 0) and (`min_fee` = truncate(`min_fee`,0)) and (`min_fee` >= 0) and ((`max_fee` is null) or (`max_fee` = truncate(`max_fee`,0)))))
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Identity-synced merchant reference data.
CREATE TABLE `merchant` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `organisation_id` bigint unsigned NOT NULL,
  `trading_name` varchar(150) NOT NULL,
  `email` varchar(254) DEFAULT NULL,
  `country_id` smallint unsigned NOT NULL,
  `identity_status` varchar(30) NOT NULL,
  `merchant_code` varchar(8) DEFAULT NULL,
  `industry_mcc` char(4) DEFAULT NULL,
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_merchant_organisation` (`organisation_id`),
  UNIQUE KEY `uq_merchant_code` (`merchant_code`),
  KEY `fk_merchant_country` (`country_id`),
  CONSTRAINT `fk_merchant_country` FOREIGN KEY (`country_id`) REFERENCES `country` (`id`),
  CONSTRAINT `ck_merchant_code` CHECK (regexp_like(`merchant_code`,_utf8mb4'^[A-Z][A-Z0-9]{2,7}$',_utf8mb4'c')),
  CONSTRAINT `ck_merchant_mcc` CHECK (regexp_like(`industry_mcc`,_utf8mb4'^[0-9]{4}$'))
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Payout service configuration from the supplied schema dump.
CREATE TABLE `merchant_service` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `merchant_id` bigint unsigned NOT NULL,
  `service_code` varchar(40) NOT NULL,
  `min_amount` decimal(15,2) NOT NULL DEFAULT '1.00',
  `max_amount` decimal(15,2) NOT NULL DEFAULT '150000.00',
  `daily_limit` decimal(15,2) NOT NULL DEFAULT '1000000.00',
  `approval_threshold` decimal(15,2) DEFAULT '0.00' COMMENT 'NULL = no approval, 0 = all payouts, N = payouts >= N',
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | SUSPENDED | CLOSED',
  `status_description` varchar(255) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `updated_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_merchant_service_code` (`merchant_id`,`service_code`),
  UNIQUE KEY `uq_merchant_service_merchant` (`id`,`merchant_id`),
  CONSTRAINT `fk_merchant_service_merchant` FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`),
  CONSTRAINT `ck_merchant_service_limits` CHECK (((`min_amount` >= 1) and (`max_amount` >= `min_amount`) and (`daily_limit` >= `max_amount`))),
  CONSTRAINT `ck_merchant_service_whole_money` CHECK (((`min_amount` = truncate(`min_amount`,0)) and (`max_amount` = truncate(`max_amount`,0)) and (`daily_limit` = truncate(`daily_limit`,0)) and ((`approval_threshold` is null) or ((`approval_threshold` >= 0) and (`approval_threshold` = truncate(`approval_threshold`,0))))))
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Effective-dated charge assignments to merchant services.
CREATE TABLE `merchant_service_charge` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `merchant_service_id` bigint unsigned NOT NULL,
  `charge_type_id` smallint unsigned NOT NULL,
  `fee_plan_id` bigint unsigned NOT NULL COMMENT 'rate rule for this charge',
  `paid_by` varchar(10) NOT NULL DEFAULT 'MERCHANT' COMMENT 'CUSTOMER = deducted from what the recipient gets, MERCHANT = added to the merchant debit',
  `payee_ref` varchar(64) DEFAULT NULL COMMENT 'who is owed it, e.g. partner id / ledger sub-account; null = the charge type account itself',
  `effective_from` datetime(3) NOT NULL,
  `effective_to` datetime(3) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `updated_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_msc_start` (`merchant_service_id`,`charge_type_id`,`effective_from`),
  KEY `fk_msc_charge_type` (`charge_type_id`),
  KEY `fk_msc_fee_plan` (`fee_plan_id`),
  CONSTRAINT `fk_msc_charge_type` FOREIGN KEY (`charge_type_id`) REFERENCES `charge_type` (`id`),
  CONSTRAINT `fk_msc_fee_plan` FOREIGN KEY (`fee_plan_id`) REFERENCES `fee_plan` (`id`),
  CONSTRAINT `fk_msc_service` FOREIGN KEY (`merchant_service_id`) REFERENCES `merchant_service` (`id`),
  CONSTRAINT `ck_msc_paid_by` CHECK ((`paid_by` in (_utf8mb4'CUSTOMER',_utf8mb4'MERCHANT'))),
  CONSTRAINT `ck_msc_window` CHECK (((`effective_to` is null) or (`effective_to` > `effective_from`)))
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Merchant callback destinations.
CREATE TABLE `merchant_webhook_endpoint` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `merchant_id` bigint unsigned NOT NULL,
  `event_group` varchar(40) NOT NULL COMMENT 'PAYOUTS',
  `url` varchar(500) NOT NULL,
  `signing_secret_ref` varchar(120) DEFAULT NULL COMMENT 'pointer to secret store, never the secret itself',
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | INACTIVE',
  `created_by` bigint unsigned DEFAULT NULL,
  `updated_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_merchant_webhook_endpoint` (`merchant_id`,`event_group`),
  CONSTRAINT `fk_merchant_webhook_endpoint_merchant` FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`),
  CONSTRAINT `ck_merchant_webhook_endpoint_url` CHECK (regexp_like(`url`,_utf8mb4'^https://'))
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Payout and batch webhook deliveries.
CREATE TABLE `merchant_webhook` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `endpoint_id` bigint unsigned NOT NULL,
  `event_type` varchar(40) NOT NULL COMMENT 'PAYOUT_SUCCESS | PAYOUT_FAILED | PAYOUT_REVERSED | BATCH_COMPLETED | PAYOUT_PENDING_APPROVAL',
  `idempotency_key` varchar(80) NOT NULL,
  `payout_id` bigint unsigned DEFAULT NULL,
  `payout_batch_id` bigint unsigned DEFAULT NULL,
  `payload` json NOT NULL,
  `next_attempt_at` datetime(3) DEFAULT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING | DELIVERED | FAILED | ABANDONED',
  `status_description` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_merchant_webhook_idempotency` (`idempotency_key`),
  KEY `fk_merchant_webhook_payout` (`payout_id`),
  KEY `fk_merchant_webhook_batch` (`payout_batch_id`),
  KEY `ix_merchant_webhook_due` (`status`,`next_attempt_at`),
  KEY `ix_merchant_webhook_endpoint` (`endpoint_id`,`created_at`),
  CONSTRAINT `fk_merchant_webhook_endpoint` FOREIGN KEY (`endpoint_id`) REFERENCES `merchant_webhook_endpoint` (`id`),
  CONSTRAINT `ck_merchant_webhook_subject` CHECK (((`payout_id` is null) <> (`payout_batch_id` is null)))
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- HTTP delivery attempts for merchant webhooks.
CREATE TABLE `merchant_webhook_attempt` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `merchant_webhook_id` bigint unsigned NOT NULL,
  `attempt_no` smallint unsigned NOT NULL,
  `http_status` smallint unsigned DEFAULT NULL,
  `response_ms` int unsigned DEFAULT NULL,
  `error_message` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_merchant_webhook_attempt` (`merchant_webhook_id`,`attempt_no`),
  CONSTRAINT `fk_merchant_webhook_attempt_webhook` FOREIGN KEY (`merchant_webhook_id`) REFERENCES `merchant_webhook` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Payout provider reference catalog.
CREATE TABLE `payment_provider` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `code` varchar(30) NOT NULL,
  `name` varchar(100) NOT NULL,
  `provider_type` varchar(20) NOT NULL COMMENT 'MOBILE_MONEY | BANK | AGGREGATOR',
  `country_id` smallint unsigned NOT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | DEGRADED | INACTIVE',
  `status_description` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payment_provider_code` (`code`),
  KEY `fk_payment_provider_country` (`country_id`),
  CONSTRAINT `fk_payment_provider_country` FOREIGN KEY (`country_id`) REFERENCES `country` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Provider payout source accounts.
CREATE TABLE `payout_account` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `payment_provider_id` bigint unsigned NOT NULL,
  `account_type` varchar(20) NOT NULL COMMENT 'B2C_SHORTCODE | B2B_SHORTCODE | BANK_ACCOUNT',
  `identifier` varchar(40) NOT NULL COMMENT 'shortcode or bank account number',
  `name` varchar(100) NOT NULL,
  `currency_id` smallint unsigned NOT NULL,
  `bank_id` int unsigned DEFAULT NULL COMMENT 'required for BANK_ACCOUNT',
  `credential_ref` varchar(120) DEFAULT NULL COMMENT 'pointer to secret store for API/initiator credentials',
  `low_balance_threshold` decimal(15,2) NOT NULL DEFAULT '0.00',
  `last_balance` decimal(17,2) DEFAULT NULL COMMENT 'latest balance the provider reported',
  `balance_reported_at` datetime(3) DEFAULT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | SUSPENDED | INACTIVE',
  `status_description` varchar(255) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `updated_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payout_account_identifier` (`payment_provider_id`,`identifier`),
  KEY `fk_payout_account_currency` (`currency_id`),
  KEY `fk_payout_account_bank` (`bank_id`),
  CONSTRAINT `fk_payout_account_bank` FOREIGN KEY (`bank_id`) REFERENCES `bank` (`id`),
  CONSTRAINT `fk_payout_account_currency` FOREIGN KEY (`currency_id`) REFERENCES `currency` (`id`),
  CONSTRAINT `fk_payout_account_provider` FOREIGN KEY (`payment_provider_id`) REFERENCES `payment_provider` (`id`),
  CONSTRAINT `ck_payout_account_bank` CHECK (((`account_type` <> _utf8mb4'BANK_ACCOUNT') or (`bank_id` is not null))),
  CONSTRAINT `ck_payout_account_whole_money` CHECK (((`low_balance_threshold` >= 0) and (`low_balance_threshold` = truncate(`low_balance_threshold`,0))))
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Merchant access to payout source accounts.
CREATE TABLE `merchant_payout_account` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `merchant_id` bigint unsigned NOT NULL,
  `payout_account_id` bigint unsigned NOT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE | INACTIVE',
  `status_description` varchar(255) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `updated_by` bigint unsigned DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_merchant_payout_account` (`merchant_id`,`payout_account_id`),
  KEY `ix_merchant_payout_account_account` (`payout_account_id`),
  CONSTRAINT `fk_merchant_payout_account_account` FOREIGN KEY (`payout_account_id`) REFERENCES `payout_account` (`id`),
  CONSTRAINT `fk_merchant_payout_account_merchant` FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Merchant payout batch records.
CREATE TABLE `payout_batch` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `public_id` binary(16) NOT NULL,
  `merchant_id` bigint unsigned NOT NULL,
  `merchant_service_id` bigint unsigned NOT NULL,
  `client_batch_reference` varchar(64) NOT NULL,
  `payment_purpose` varchar(20) NOT NULL DEFAULT 'BUSINESS' COMMENT 'SALARY | BUSINESS | PROMOTION | SUPPLIER | REFUND; copied to every item',
  `source` varchar(20) NOT NULL COMMENT 'FILE_UPLOAD | API',
  `file_name` varchar(200) DEFAULT NULL,
  `file_sha256` binary(32) DEFAULT NULL,
  `item_count` int unsigned NOT NULL COMMENT 'declared by the merchant; checked against the items',
  `total_amount` decimal(17,2) NOT NULL COMMENT 'declared by the merchant; checked against the items',
  `validation_errors` json DEFAULT NULL COMMENT '[{"row":12,"field":"phone_number","code":"INVALID_PHONE"}, ...]',
  `created_by` bigint unsigned NOT NULL,
  `approved_by` bigint unsigned DEFAULT NULL,
  `approved_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'RECEIVED' COMMENT 'RECEIVED | VALIDATED | PENDING_APPROVAL | APPROVED | PROCESSING | COMPLETED | PARTIALLY_COMPLETED | REJECTED | CANCELLED',
  `status_description` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payout_batch_public` (`public_id`),
  UNIQUE KEY `uq_payout_batch_client_ref` (`merchant_id`,`client_batch_reference`),
  UNIQUE KEY `uq_payout_batch_service` (`id`,`merchant_id`,`merchant_service_id`),
  UNIQUE KEY `uq_payout_batch_file` (`merchant_id`,`file_sha256`),
  KEY `fk_payout_batch_service` (`merchant_service_id`,`merchant_id`),
  CONSTRAINT `fk_payout_batch_service` FOREIGN KEY (`merchant_service_id`, `merchant_id`) REFERENCES `merchant_service` (`id`, `merchant_id`),
  CONSTRAINT `ck_payout_batch_file` CHECK (((`source` <> _utf8mb4'FILE_UPLOAD') or ((`file_name` is not null) and (`file_sha256` is not null)))),
  CONSTRAINT `ck_payout_batch_four_eyes` CHECK (((`approved_by` is null) or (`approved_by` <> `created_by`))),
  CONSTRAINT `ck_payout_batch_totals` CHECK (((`item_count` > 0) and (`total_amount` > 0) and (`total_amount` = truncate(`total_amount`,0))))
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Payout transaction records.
CREATE TABLE `payout` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `public_id` binary(16) NOT NULL,
  `merchant_id` bigint unsigned NOT NULL,
  `merchant_service_id` bigint unsigned NOT NULL,
  `merchant_transaction_reference` varchar(64) NOT NULL,
  `payout_batch_id` bigint unsigned DEFAULT NULL,
  `payout_account_id` bigint unsigned NOT NULL,
  `destination_type` varchar(20) NOT NULL COMMENT 'MOBILE_MONEY | BANK_ACCOUNT | TILL | PAYBILL',
  `destination_account` varchar(40) NOT NULL,
  `destination_reference` varchar(40) DEFAULT NULL,
  `bank_id` int unsigned DEFAULT NULL,
  `recipient_name` varchar(120) DEFAULT NULL COMMENT 'name given by the merchant',
  `verified_name` varchar(120) DEFAULT NULL COMMENT 'name returned by the provider',
  `amount` decimal(15,2) NOT NULL,
  `customer_charges` decimal(15,2) NOT NULL DEFAULT '0.00' COMMENT 'sum of payout_charge.amount paid by the recipient',
  `merchant_charges` decimal(15,2) NOT NULL DEFAULT '0.00' COMMENT 'sum of payout_charge.amount paid by the merchant',
  `total_debit` decimal(15,2) GENERATED ALWAYS AS ((`amount` + `merchant_charges`)) STORED,
  `recipient_amount` decimal(15,2) GENERATED ALWAYS AS ((`amount` - `customer_charges`)) STORED,
  `description` varchar(100) DEFAULT NULL,
  `payment_purpose` varchar(20) NOT NULL DEFAULT 'BUSINESS' COMMENT 'SALARY | BUSINESS | PROMOTION | SUPPLIER | REFUND; M-Pesa CommandID and bank purpose code come from this',
  `rail` varchar(20) DEFAULT NULL COMMENT 'MOBILE_MONEY | B2B | PESALINK | RTGS; set when submitted',
  `channel` varchar(20) NOT NULL COMMENT 'API | PORTAL | BATCH | SYSTEM',
  `created_by` bigint unsigned DEFAULT NULL COMMENT 'user/app that requested it; null for SYSTEM',
  `approved_by` bigint unsigned DEFAULT NULL,
  `approved_at` datetime(3) DEFAULT NULL,
  `provider_request_id` varchar(64) DEFAULT NULL COMMENT 'id we sent to the provider (e.g. OriginatorConversationID)',
  `provider_transaction_id` varchar(64) DEFAULT NULL COMMENT 'provider receipt number',
  `result_code` varchar(40) DEFAULT NULL,
  `result_description` varchar(255) DEFAULT NULL,
  `submitted_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  `ledger_entry_id` bigint unsigned DEFAULT NULL COMMENT 'id in the external ledger service',
  `status` varchar(30) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING | PENDING_APPROVAL | APPROVED | SUBMITTED | SUCCESS | FAILED | UNKNOWN | REVERSED | CANCELLED',
  `status_description` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payout_public` (`public_id`),
  UNIQUE KEY `uq_payout_idempotency` (`merchant_id`,`merchant_transaction_reference`),
  UNIQUE KEY `uq_payout_provider` (`payout_account_id`,`provider_request_id`),
  UNIQUE KEY `uq_payout_receipt` (`payout_account_id`,`provider_transaction_id`),
  KEY `fk_payout_service` (`merchant_service_id`,`merchant_id`),
  KEY `fk_payout_account` (`merchant_id`,`payout_account_id`),
  KEY `fk_payout_batch` (`payout_batch_id`,`merchant_id`,`merchant_service_id`),
  KEY `fk_payout_bank` (`bank_id`),
  KEY `ix_payout_status` (`status`,`created_at`),
  KEY `ix_payout_destination` (`destination_account`,`created_at`),
  KEY `ix_payout_merchant` (`merchant_id`,`created_at`),
  CONSTRAINT `fk_payout_account` FOREIGN KEY (`merchant_id`, `payout_account_id`) REFERENCES `merchant_payout_account` (`merchant_id`, `payout_account_id`),
  CONSTRAINT `fk_payout_bank` FOREIGN KEY (`bank_id`) REFERENCES `bank` (`id`),
  CONSTRAINT `fk_payout_batch` FOREIGN KEY (`payout_batch_id`, `merchant_id`, `merchant_service_id`) REFERENCES `payout_batch` (`id`, `merchant_id`, `merchant_service_id`),
  CONSTRAINT `fk_payout_service` FOREIGN KEY (`merchant_service_id`, `merchant_id`) REFERENCES `merchant_service` (`id`, `merchant_id`),
  CONSTRAINT `ck_payout_amount` CHECK (((`amount` > 0) and (`customer_charges` < `amount`))),
  CONSTRAINT `ck_payout_destination` CHECK ((((`destination_type` <> _utf8mb4'BANK_ACCOUNT') or (`bank_id` is not null)) and ((`destination_type` <> _utf8mb4'PAYBILL') or (`destination_reference` is not null)))),
  CONSTRAINT `ck_payout_four_eyes` CHECK (((`approved_by` is null) or (`created_by` is null) or (`approved_by` <> `created_by`))),
  CONSTRAINT `ck_payout_rail` CHECK (((`rail` is null) or ((`destination_type` = _utf8mb4'MOBILE_MONEY') and (`rail` = _utf8mb4'MOBILE_MONEY')) or ((`destination_type` in (_utf8mb4'TILL',_utf8mb4'PAYBILL')) and (`rail` = _utf8mb4'B2B')) or ((`destination_type` = _utf8mb4'BANK_ACCOUNT') and (`rail` in (_utf8mb4'PESALINK',_utf8mb4'RTGS'))))),
  CONSTRAINT `ck_payout_rtgs` CHECK (((`destination_type` <> _utf8mb4'BANK_ACCOUNT') or (`amount` < 1000000) or (`rail` is null) or (`rail` = _utf8mb4'RTGS'))),
  CONSTRAINT `ck_payout_success` CHECK (((`status` not in (_utf8mb4'SUCCESS',_utf8mb4'REVERSED')) or (`provider_transaction_id` is not null))),
  CONSTRAINT `ck_payout_whole_money` CHECK (((`amount` = truncate(`amount`,0)) and (`customer_charges` = truncate(`customer_charges`,0)) and (`customer_charges` >= 0) and (`merchant_charges` = truncate(`merchant_charges`,0)) and (`merchant_charges` >= 0)))
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Payout exception and reconciliation cases.
CREATE TABLE `payout_case` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `payout_id` bigint unsigned NOT NULL,
  `reason_code` varchar(40) NOT NULL COMMENT 'UNKNOWN_STATUS | RETURNED | REVERSED | LOW_BALANCE',
  `resolution` varchar(30) DEFAULT NULL COMMENT 'CONFIRMED_SUCCESS | CONFIRMED_FAILED | REFUNDED_TO_MERCHANT | RESENT',
  `resolved_by` bigint unsigned DEFAULT NULL,
  `resolved_at` datetime(3) DEFAULT NULL,
  `provider_reference` varchar(80) DEFAULT NULL COMMENT 'return/reversal reference from the provider',
  `status` varchar(30) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN | IN_REVIEW | RESOLVED',
  `status_description` varchar(255) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `ix_payout_case_payout` (`payout_id`),
  KEY `ix_payout_case_open` (`status`,`created_at`),
  CONSTRAINT `fk_payout_case_payout` FOREIGN KEY (`payout_id`) REFERENCES `payout` (`id`),
  CONSTRAINT `ck_payout_case_resolution` CHECK (((`resolution` is null) = (`resolved_at` is null)))
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Frozen charge components for payouts.
CREATE TABLE `payout_charge` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `payout_id` bigint unsigned NOT NULL,
  `charge_type_id` smallint unsigned NOT NULL,
  `merchant_service_charge_id` bigint unsigned DEFAULT NULL COMMENT 'null when the charge type default applied',
  `fee_plan_id` bigint unsigned NOT NULL,
  `base_amount` decimal(15,2) NOT NULL COMMENT 'what the charge was calculated on',
  `amount` decimal(15,2) NOT NULL,
  `paid_by` varchar(10) NOT NULL COMMENT 'CUSTOMER | MERCHANT',
  `payee_ref` varchar(64) DEFAULT NULL,
  `ledger_account_code` varchar(60) NOT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payout_charge` (`payout_id`,`charge_type_id`),
  KEY `fk_pc_assignment` (`merchant_service_charge_id`),
  KEY `fk_pc_fee_plan` (`fee_plan_id`),
  KEY `ix_payout_charge_type` (`charge_type_id`,`created_at`),
  CONSTRAINT `fk_pc_assignment` FOREIGN KEY (`merchant_service_charge_id`) REFERENCES `merchant_service_charge` (`id`),
  CONSTRAINT `fk_pc_charge_type` FOREIGN KEY (`charge_type_id`) REFERENCES `charge_type` (`id`),
  CONSTRAINT `fk_pc_fee_plan` FOREIGN KEY (`fee_plan_id`) REFERENCES `fee_plan` (`id`),
  CONSTRAINT `fk_pc_payout` FOREIGN KEY (`payout_id`) REFERENCES `payout` (`id`),
  CONSTRAINT `ck_pc_paid_by` CHECK ((`paid_by` in (_utf8mb4'CUSTOMER',_utf8mb4'MERCHANT'))),
  CONSTRAINT `ck_pc_whole_money` CHECK (((`amount` >= 0) and (`amount` = truncate(`amount`,0)) and (`base_amount` >= 0)))
) ENGINE=InnoDB AUTO_INCREMENT=32 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Provider callback audit records.
CREATE TABLE `provider_payout_callback` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `payout_account_id` bigint unsigned NOT NULL,
  `message_type` varchar(20) NOT NULL COMMENT 'RESULT | TIMEOUT | STATUS | REVERSAL | BALANCE',
  `provider_request_id` varchar(64) DEFAULT NULL,
  `provider_transaction_id` varchar(64) DEFAULT NULL,
  `result_code` varchar(40) DEFAULT NULL,
  `payload` json NOT NULL,
  `payload_sha256` binary(32) NOT NULL COMMENT 'deduplicates resent messages',
  `payout_id` bigint unsigned DEFAULT NULL COMMENT 'set when matched',
  `decision` varchar(20) NOT NULL COMMENT 'APPLIED | UNMATCHED | DUPLICATE | IGNORED',
  `reason_code` varchar(40) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_provider_payout_callback` (`payout_account_id`,`message_type`,`payload_sha256`),
  KEY `fk_provider_payout_callback_payout` (`payout_id`),
  KEY `ix_provider_payout_callback_request` (`payout_account_id`,`provider_request_id`),
  KEY `ix_provider_payout_callback_time` (`decision`,`created_at`),
  CONSTRAINT `fk_provider_payout_callback_account` FOREIGN KEY (`payout_account_id`) REFERENCES `payout_account` (`id`),
  CONSTRAINT `fk_provider_payout_callback_payout` FOREIGN KEY (`payout_id`) REFERENCES `payout` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
