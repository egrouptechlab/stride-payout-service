-- MySQL cannot rename a column while check constraints still reference it.
ALTER TABLE `payout`
  DROP CHECK `ck_payout_rail`,
  DROP CHECK `ck_payout_rtgs`,
  RENAME COLUMN `rail` TO `delivery_method`;

ALTER TABLE `payout`
  ADD CONSTRAINT `ck_payout_delivery_method` CHECK (((`delivery_method` is null) or ((`destination_type` = _utf8mb4'MOBILE_MONEY') and (`delivery_method` = _utf8mb4'MOBILE_MONEY')) or ((`destination_type` in (_utf8mb4'TILL',_utf8mb4'PAYBILL')) and (`delivery_method` = _utf8mb4'B2B')) or ((`destination_type` = _utf8mb4'BANK_ACCOUNT') and (`delivery_method` in (_utf8mb4'PESALINK',_utf8mb4'RTGS'))))),
  ADD CONSTRAINT `ck_payout_rtgs` CHECK (((`destination_type` <> _utf8mb4'BANK_ACCOUNT') or (`amount` < 1000000) or (`delivery_method` is null) or (`delivery_method` = _utf8mb4'RTGS')));
