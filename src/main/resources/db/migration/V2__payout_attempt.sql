-- Preserve each provider submission separately so unknown outcomes can be reconciled without automatic redispatch.
CREATE TABLE `payout_attempt` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `payout_id` bigint unsigned NOT NULL,
  `attempt_number` int unsigned NOT NULL,
  `provider_code` varchar(40) NOT NULL,
  `source_account_id` bigint unsigned NOT NULL,
  `state` varchar(30) NOT NULL COMMENT 'PREPARED | CALLING | ACCEPTED | UNKNOWN | REJECTED | SETTLED',
  `provider_correlation_id` varchar(64) DEFAULT NULL,
  `provider_transaction_id` varchar(64) DEFAULT NULL,
  `response_code` varchar(40) DEFAULT NULL,
  `response_description` varchar(255) DEFAULT NULL,
  `started_at` datetime(3) DEFAULT NULL,
  `responded_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_payout_attempt_number` (`payout_id`,`attempt_number`),
  UNIQUE KEY `uq_payout_attempt_provider` (`source_account_id`,`provider_correlation_id`),
  KEY `ix_payout_attempt_state` (`state`,`created_at`),
  KEY `ix_payout_attempt_payout` (`payout_id`,`created_at`),
  CONSTRAINT `fk_payout_attempt_payout` FOREIGN KEY (`payout_id`) REFERENCES `payout` (`id`),
  CONSTRAINT `fk_payout_attempt_account` FOREIGN KEY (`source_account_id`) REFERENCES `payout_account` (`id`)
);
