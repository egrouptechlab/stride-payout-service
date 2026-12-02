-- Existing percentage tiers keep percentage calculation; all others use fixed bands.
ALTER TABLE `fee_plan_tier`
  ADD COLUMN `fee_type` varchar(20) NOT NULL DEFAULT 'FLAT_BANDS' AFTER `fee_plan_id`;

UPDATE `fee_plan_tier`
SET `fee_type` = 'PERCENT'
WHERE `fee_percent` > 0;

ALTER TABLE `fee_plan_tier`
  ADD CONSTRAINT `ck_fee_plan_tier_type`
  CHECK (`fee_type` IN ('FLAT_BANDS', 'PERCENT'));
