-- Preserve the original currency for Finance results and future providers.
ALTER TABLE `payout` ADD COLUMN `currency` char(3) NOT NULL DEFAULT 'KES' AFTER `amount`;
