-- =====================================================================================
-- V1.38.0  More Sri Lankan banks, their SMS senders (INACTIVE) and template DRAFTS
-- =====================================================================================
-- Testers on banks we don't read yet (NSB, People's, Sampath ...) asked for them. This adds:
--
--   * 14 banks to the registry by their CBSL code (codes: samma89/Sri-Lanka-Bank-and-Branch-List).
--   * 9 sender ids from a public open-source parser, all is_active = false. Phones only get active
--     senders (ReferenceSyncServiceImpl), so no new bank appears in the app's setup picker until
--     an admin turns its sender on in Admin > SMS > Senders, after its templates are published.
--   * 14 template drafts in the admin changeset (bi_config_change, op CREATE), like V1.22.0.
--     Nothing reaches a phone until an admin reviews and publishes them.
--     Each draft is saved switched OFF ('active' false). The publish check refuses an active template
--     whose sender is inactive, so active drafts here would block every other admin publish. To take
--     a bank live: turn its sender on, switch its reviewed drafts on, then publish.
--
-- Confidence, written into each field map's "evidence":
--   PUBLIC_REDACTED_REAL_SMS     People's Bank account alerts (4 drafts), from real redacted messages
--                                in leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt.
--   RECONSTRUCTED_NOT_REAL_SMS   People's Card, Sampath, NDB, Nations Trust, DFCC, Pan Asia (10 drafts):
--                                salli's own reconstructions of the wording, not real messages.
--                                Publish only after a tester confirms one redacted real SMS.
--
-- Not added, on purpose:
--   * People's "Mobile Payment / Fund transfer / Bill / QR Payment Successful" confirmations: the same
--     payment also arrives as an account debit, so reading both would count the money twice.
--   * NSB, Union, Cargills, HDFC, SDB, RDB, HSBC, Standard Chartered, Citibank: no public sample and
--     no verified sender id. Their bank rows are added so an admin can add both from tester samples.
--
-- Re-runnable: ON CONFLICT DO NOTHING (any key, so an admin-added bank of the same name is kept);
-- drafts are skipped when the bank already has an active template or a draft of that type.
-- created_by 00000000-0000-0000-0000-000000000000 = this migration.
-- =====================================================================================

INSERT INTO budget_insights.bi_bank (bank_code, bank_name, is_active, created_at) VALUES
    ('7135', 'People''s Bank', true, now()),
    ('7719', 'National Savings Bank (NSB)', true, now()),
    ('7214', 'NDB Bank', true, now()),
    ('7162', 'Nations Trust Bank', true, now()),
    ('7454', 'DFCC Bank', true, now()),
    ('7311', 'Pan Asia Bank', true, now()),
    ('7302', 'Union Bank', true, now()),
    ('7481', 'Cargills Bank', true, now()),
    ('7737', 'HDFC Bank', true, now()),
    ('7728', 'Sanasa Development Bank', true, now()),
    ('7755', 'Regional Development Bank', true, now()),
    ('7092', 'HSBC', true, now()),
    ('7038', 'Standard Chartered', true, now()),
    ('7047', 'Citibank', true, now())
ON CONFLICT DO NOTHING;

-- Sender ids from leadsgen-tech/salli (Apache-2.0) parser/src/main/kotlin/lk/salli/parser/templates. INACTIVE.
INSERT INTO budget_insights.bi_sms_sender_allowlist
    (id, bank_code, sender_id, country_code, is_active)
VALUES
    ('b1e50000-0000-4000-a000-000000000101'::uuid, '7135', 'PeoplesBank', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000102'::uuid, '7135', 'PeoplesCard', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000103'::uuid, '7278', 'SAMPCCTXN', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000104'::uuid, '7278', 'SAMPATHTXN', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000105'::uuid, '7214', 'NDB CARD', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000106'::uuid, '7162', 'NationsSMS', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000107'::uuid, '7454', 'DFCC Info', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000108'::uuid, '7454', 'DFCC Alerts', 'LK', false),
    ('b1e50000-0000-4000-a000-000000000109'::uuid, '7311', 'PanAsiaBank', 'LK', false)
ON CONFLICT DO NOTHING;

WITH v (id, bank_code, message_type, pattern, field_map) AS (
  VALUES
    ('b1e70000-0000-4000-a000-000000000101'::uuid, '7135', 'POS_TXN',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been [Dd]ebited by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\(POS @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4}) at (?<merchant>[^)]+)\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "CARD_PURCHASE", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["Debit-card purchase from the account; the shop is after `at`."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000102'::uuid, '7135', 'ATM_RECEIPT',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been [Dd]ebited by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\(ATM @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4}) at (?<merchant>[^)]+)\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "ATM_WITHDRAWAL", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["ATM cash withdrawal; the merchant is the ATM location."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000103'::uuid, '7135', 'CRM_DEPOSIT',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been [Cc]redited by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\((?<channel>CDM|Cash payment|Cash Depo\.) @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4})(?: at (?<merchant>[^)]+))?\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "CASH_DEPOSIT", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "CREDIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE", "fallbackGroup": "channel"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["Cash deposit by machine (CDM) or at a branch (Cash payment / Cash Depo.)."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000104'::uuid, '7135', 'ACCOUNT_TXN',
     $re$^Dear Sir/Madam, Your A/C \(?[0-9][0-9*-]*[0-9]\)? has been (?<dir>[Dd]ebited|[Cc]redited)(?: \(Reversal\))? by Rs\. ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ?\((?!POS |ATM |CDM |Cash payment |Cash Depo\. )(?<merchant>[^@)]+?) @(?<time>[0-9]{1,2}:[0-9]{2}) (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4})(?: at [^)]+)?\)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesBank"], "logicalType": "ACCOUNT_TRANSACTION", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"group": "dir", "normalise": "LOWERCASE_REMOVE_WHITESPACE", "map": {"debited": "DEBIT", "credited": "CREDIT"}}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"policy": "ABSENT", "reason": "People's Bank shows 2 digits (280-2001****68); a tail must be exactly 4. Never padded."}, "evidence": {"status": "PUBLIC_REDACTED_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) samples/redacted/peoplesbank.txt"}, "notes": ["LPAY / PeoPAY / Just Pay transfers, eRem remittances and reversals. The channel words are the merchant.", "POS, ATM and cash deposits have their own templates and are excluded here."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000105'::uuid, '7135', 'CREDIT_CARD_PURCHASE',
     $re$^Peoples Card X-X-X-(?<tail>[0-9]{4}) trxn (?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) @ (?<merchant>.+?)\.(?: \[Av\.Bal|$)$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PeoplesCard"], "logicalType": "CARD_PURCHASE", "instrumentType": "CARD", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"source": "SMS_RECEIVED_DATE", "zone": "Asia/Colombo"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/PeoplesCardFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Credit card purchase."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000106'::uuid, '7278', 'CREDIT_CARD_PURCHASE',
     $re$^Cr Crd no\.*\*+(?<tail>[0-9]{4}) Auth Pmt (?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) at (?<merchant>.+?) (?:on [A-Z]{3}-[0-9]{2} )?Avl Bal $re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["SAMPCCTXN"], "logicalType": "CARD_PURCHASE", "instrumentType": "CARD", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"source": "SMS_RECEIVED_DATE", "zone": "Asia/Colombo"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/SampathFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Credit card authorisation. Avl Bal is the remaining limit, not read."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000107'::uuid, '7278', 'ACCOUNT_TXN',
     $re$^(?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) (?<dir>debited|credited) (?:from|to) AC \*+(?<tail>[0-9]{4}) (?:at|for) (?<merchant>.+?) -?[0-9]{6,} on (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4}) $re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["SAMPATHTXN"], "logicalType": "ACCOUNT_TRANSACTION", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"group": "dir", "normalise": "LOWERCASE_REMOVE_WHITESPACE", "map": {"debited": "DEBIT", "credited": "CREDIT"}}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/SampathFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Debit card purchases and Vishwa transfers. ATM withdrawals (`via ATM at`) have their own template."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000108'::uuid, '7278', 'ATM_RECEIPT',
     $re$^(?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) debited from AC \*+(?<tail>[0-9]{4}) via ATM at (?<merchant>.+?) [0-9]{6,} on (?<date>[0-9]{2}/[0-9]{2}/[0-9]{4}) $re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["SAMPATHTXN"], "logicalType": "ATM_WITHDRAWAL", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MM/yyyy"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/SampathFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["ATM cash withdrawal."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000109'::uuid, '7214', 'CARD_PURCHASE',
     $re$^Card [0-9]{4}\*+(?<tail>[0-9]{4}) Debited (?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) (?<merchant>.+?) +[0-9]{6,} (?<date>[0-9]{4}-[0-9]{2}-[0-9]{2}) [0-9]{2}:[0-9]{2}$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["NDB CARD"], "logicalType": "CARD_PURCHASE", "instrumentType": "CARD", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "yyyy-MM-dd"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/NdbFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Card debit. Only `Debited` is read; NDB ALERTS statement notices are not."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000110'::uuid, '7162', 'CARD_PURCHASE',
     $re$^Transaction approved on your Card [0-9]{4}\*+(?<tail>[0-9]{4}) for (?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) at (?<merchant>.+?) Available Bal$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["NationsSMS"], "logicalType": "CARD_PURCHASE", "instrumentType": "CARD", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"source": "SMS_RECEIVED_DATE", "zone": "Asia/Colombo"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/NtbFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Approved card purchase. Declined messages do not match."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000111'::uuid, '7162', 'CEFTS_OUTWARD',
     $re$^Other Bank Transfer \(CEFTS\) was performed from account \.+(?<tail>[0-9]{4}) for LKR (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) to (?<merchant>.+)$$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["NationsSMS"], "logicalType": "TRANSFER", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"source": "SMS_RECEIVED_DATE", "zone": "Asia/Colombo"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/NtbFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Transfer to another bank; the payee is the merchant."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000112'::uuid, '7454', 'CARD_ALERT',
     $re$^(?<dir>DEBITED|CREDITED) (?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) ON \((?<date>[0-9]{2}/[A-Za-z]{3}/[0-9]{4}) [0-9]{2}:[0-9]{2}\) CARD: (?<merchant>.+?) CARD\*+(?<tail>[0-9]{4})$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["DFCC Info"], "logicalType": "CARD_PURCHASE", "instrumentType": "CARD", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"group": "dir", "normalise": "LOWERCASE_REMOVE_WHITESPACE", "map": {"debited": "DEBIT", "credited": "CREDIT"}}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd/MMM/yyyy"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/DfccFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Card debit or credit (refund)."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000113'::uuid, '7454', 'ACCOUNT_TXN',
     $re$^Your A/C No: \*+(?<tail>[0-9]{4}) has been (?<dir>debited|credited) with LKR ?(?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) on (?<date>[0-9]{2} [A-Za-z]{3} [0-9]{4}) ref: (?<merchant>.+?)\. Available bal$re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["DFCC Alerts"], "logicalType": "ACCOUNT_TRANSACTION", "instrumentType": "BANK", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"value": "LKR"}, "direction": {"group": "dir", "normalise": "LOWERCASE_REMOVE_WHITESPACE", "map": {"debited": "DEBIT", "credited": "CREDIT"}}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"group": "date", "format": "dd MMM yyyy"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/DfccFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Account debit or credit; the ref text is the merchant."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb),

    ('b1e70000-0000-4000-a000-000000000114'::uuid, '7311', 'CREDIT_CARD_PURCHASE',
     $re$^Cr Crd no\.*\*+(?<tail>[0-9]{4}) Auth Pmt (?<currency>[A-Z]{3}) (?<amount>[0-9][0-9,]*(?:\.[0-9]{1,2})?|\.[0-9]{1,2}) at (?<merchant>.+?) (?:on [A-Z]{3}-[0-9]{2} )?Avl Bal $re$,
     $fm$ {"fieldMapVersion": 1, "senders": ["PanAsiaBank"], "logicalType": "CARD_PURCHASE", "instrumentType": "CARD", "amount": {"group": "amount", "normalise": "REMOVE_THOUSANDS_SEPARATOR_PAD_LEADING_ZERO"}, "currency": {"group": "currency", "onlyAccepted": "LKR", "otherwise": "SERVER_REJECTS_BY_DESIGN"}, "direction": {"value": "DEBIT"}, "merchant": {"group": "merchant", "normalise": "TRIM_COLLAPSE_WHITESPACE"}, "txnDate": {"source": "SMS_RECEIVED_DATE", "zone": "Asia/Colombo"}, "txnTime": null, "maskedTail": {"group": "tail", "digits": 4}, "evidence": {"status": "RECONSTRUCTED_NOT_REAL_SMS", "source": "https://github.com/leadsgen-tech/salli (Apache-2.0) parser/src/test/.../fixtures/PanAsiaFixtures.kt", "warning": "Built from a third party's reconstruction, not a real SMS. Do not publish until a tester confirms one redacted real SMS."}, "notes": ["Same card-processor wording as Sampath credit cards; told apart by sender."], "reference": {"use": "NOT_SENT", "reason": "IngestMessage has no reference field."}} $fm$::jsonb)
),
todo AS (
  SELECT v.* FROM v
  WHERE NOT EXISTS (SELECT 1 FROM budget_insights.bi_bank_parser_template t
                    WHERE t.bank_code = v.bank_code AND t.message_type = v.message_type AND t.is_active)
    AND NOT EXISTS (SELECT 1 FROM budget_insights.bi_config_change c
                    WHERE c.entity_type = 'TEMPLATE'
                      AND (c.target_id = v.id
                           OR (c.payload ->> 'bankCode' = v.bank_code
                               AND c.payload ->> 'messageType' = v.message_type)))
),
added AS (
  INSERT INTO budget_insights.bi_config_change
      (id, entity_type, target_id, op, payload, before_state, created_by, created_at, updated_by, updated_at)
  SELECT gen_random_uuid(), 'TEMPLATE', todo.id, 'CREATE',
         jsonb_build_object('bankCode', todo.bank_code, 'messageType', todo.message_type,
                            'pattern', todo.pattern, 'fieldMap', todo.field_map,
                            'templateVersion', 1, 'active', false, 'builderSpec', NULL),
         NULL, '00000000-0000-0000-0000-000000000000'::uuid, now(),
         '00000000-0000-0000-0000-000000000000'::uuid, now()
  FROM todo
  ON CONFLICT ON CONSTRAINT ux_bi_cc_target DO NOTHING
  RETURNING 1
)
UPDATE budget_insights.bi_config_changeset
SET revision = revision + 1, updated_at = now()
WHERE id = 1 AND EXISTS (SELECT 1 FROM added);
