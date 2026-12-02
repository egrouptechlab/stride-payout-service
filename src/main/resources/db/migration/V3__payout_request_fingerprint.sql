-- Detect reuse of a merchant origin reference with different payout details.
ALTER TABLE `payout` ADD COLUMN `request_sha256` binary(32) NULL AFTER `merchant_transaction_reference`;

-- Safaricom callbacks identify their request by ConversationID, assigned in the acknowledgement.
ALTER TABLE `payout` MODIFY COLUMN `provider_request_id` varchar(64) DEFAULT NULL
  COMMENT 'provider callback correlation (Safaricom ConversationID)';
