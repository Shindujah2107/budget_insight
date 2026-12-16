-- =====================================================================================
-- V1.38.1  Switch on People's Bank SMS reading (account alerts only)
-- =====================================================================================
-- Roch approved (2026-12-16) turning on People's Bank, the one new bank whose templates are built
-- from real (public, redacted) messages. This publishes the four V1.38.0 People's drafts as an
-- admin publish would and turns on the PeoplesBank sender:
--   POS_TXN, ATM_RECEIPT, CRM_DEPOSIT, ACCOUNT_TXN  (sender PeoplesBank, bank 7135)
-- People's credit cards (PeoplesCard) stay off: that wording is reconstructed, not real.
--
-- The four drafts are removed from the admin changeset (they are live now; a second copy would be
-- a duplicate template at publish). A release row moves the template version, so phones download
-- the templates and re-read the last three months for customers who chose People's Bank.
-- Re-runnable: ON CONFLICT DO NOTHING, and the release is written once.
-- =====================================================================================

UPDATE budget_insights.bi_sms_sender_allowlist
SET is_active = true, updated_at = now()
WHERE bank_code = '7135' AND sender_id = 'PeoplesBank' AND NOT is_active;

INSERT INTO budget_insights.bi_bank_parser_template
    (id, bank_code, message_type, pattern, field_map, template_version, is_active)
VALUES
    ('b1e70000-0000-4000-a000-000000000101'::uuid, '7135', 'POS_TXN',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been [Dd]ebited by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\(POS @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4}) at (?<merchant>[^)]+)\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "CARD_PURCHASE", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["Debit-card purchase from the account; the shop is after `at`."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb,
     1, true),
    ('b1e70000-0000-4000-a000-000000000102'::uuid, '7135', 'ATM_RECEIPT',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been [Dd]ebited by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\(ATM @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4}) at (?<merchant>[^)]+)\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "ATM_WITHDRAWAL", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["ATM cash withdrawal; the merchant is the ATM location."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb,
     1, true),
    ('b1e70000-0000-4000-a000-000000000103'::uuid, '7135', 'CRM_DEPOSIT',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been [Cc]redited by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\((?<channel>CDM|Cash payment|Cash Depo\.) @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4})(?: at (?<merchant>[^)]+))?\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "CASH_DEPOSIT", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "CREDIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE", "fallbackGroup": "channel"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["Cash deposit by machine (CDM) or at a branch (Cash payment / Cash Depo.)."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb,
     1, true),
    ('b1e70000-0000-4000-a000-000000000104'::uuid, '7135', 'ACCOUNT_TXN',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been (?<dir>[Dd]ebited|[Cc]redited)(?: \(Reversal\))? by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\((?!POS |ATM |CDM |Cash payment |Cash Depo\. )(?<merchant>[^@)]+?) @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4})(?: at [^)]+)?\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "ACCOUNT_TRANSACTION", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"group": "dir", "normalise": "LOWERCASE_REMOVE_WHITESPACE", "map": {"debited": "DEBIT", "credited": "CREDIT"}}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["LPAY / PeoPAY / Just Pay transfers, eRem remittances and reversals. The channel words are the merchant.", "POS, ATM and cash deposits have their own templates and are excluded here."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb,
     1, true)
ON CONFLICT DO NOTHING;

WITH gone AS (
  DELETE FROM budget_insights.bi_config_change
  WHERE entity_type = 'TEMPLATE' AND target_id IN ('b1e70000-0000-4000-a000-000000000101'::uuid, 'b1e70000-0000-4000-a000-000000000102'::uuid, 'b1e70000-0000-4000-a000-000000000103'::uuid, 'b1e70000-0000-4000-a000-000000000104'::uuid)
  RETURNING 1
)
UPDATE budget_insights.bi_config_changeset
SET revision = revision + 1, updated_at = now()
WHERE id = 1 AND EXISTS (SELECT 1 FROM gone);

INSERT INTO budget_insights.bi_reference_release
    (version, published_by, published_by_role, reason, change_count, summary, diff)
SELECT COALESCE(MAX(version), 0) + 1, NULL, 'FLYWAY',
       'People''s Bank account alerts switched on (V1.38.1)', 5,
       '{"templates": 4, "senders": 1}'::jsonb,
       '[{"entity": "TEMPLATE", "op": "CREATE", "bankCode": "7135", "messageType": "POS_TXN"}, {"entity": "TEMPLATE", "op": "CREATE", "bankCode": "7135", "messageType": "ATM_RECEIPT"}, {"entity": "TEMPLATE", "op": "CREATE", "bankCode": "7135", "messageType": "CRM_DEPOSIT"}, {"entity": "TEMPLATE", "op": "CREATE", "bankCode": "7135", "messageType": "ACCOUNT_TXN"}, {"entity": "SENDER", "op": "UPDATE", "bankCode": "7135", "senderId": "PeoplesBank"}]'::jsonb
FROM budget_insights.bi_reference_release
WHERE NOT EXISTS (SELECT 1 FROM budget_insights.bi_reference_release
                  WHERE reason = 'People''s Bank account alerts switched on (V1.38.1)');
