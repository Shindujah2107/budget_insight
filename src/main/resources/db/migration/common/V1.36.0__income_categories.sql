SET lock_timeout = '3s';

-- =====================================================================================
-- V1.36.0  Income categories
--
-- Money coming in had only spending categories to choose from (a salary ended up under Work).
-- This adds a kind to every category and eight income categories:
--
--   Salary, Business, Freelance, Rent received, Interest, Gift, Refund, Other income
--
--   * kind = 'SPEND' for every existing category (the default), 'INCOME' for the new ones.
--   * Income categories are only for money in: the API refuses them on a payment (money out) and
--     on a budget cap. Spending totals, budgets, the month plan and Ask Mate already count money
--     out only; spend_type EXCLUDED and no 50/30/20 bucket keep them out of spending answers too.
--   * Money in whose bank text says SALARY is put under Salary by the categorisation engine.
--   * Existing transactions are not moved: a customer recategorises old income themselves.
--
-- Additive only: a new column with a default and new rows ON CONFLICT DO NOTHING, so a re-run (or
-- an admin's later edits to names, icons or colours) is never overwritten.
-- =====================================================================================

ALTER TABLE budget_insights.bi_category
    ADD COLUMN IF NOT EXISTS kind varchar(8) NOT NULL DEFAULT 'SPEND';

ALTER TABLE budget_insights.bi_category
    DROP CONSTRAINT IF EXISTS ck_bi_category_kind;
ALTER TABLE budget_insights.bi_category
    ADD CONSTRAINT ck_bi_category_kind CHECK (kind IN ('SPEND', 'INCOME'));

COMMENT ON COLUMN budget_insights.bi_category.kind IS
    'SPEND (money out, the default) or INCOME (money in only: never a payment or a budget cap)';

INSERT INTO budget_insights.bi_category
    (id, code, name_en, name_si, name_ta, icon_key, colour_hex, spend_bucket, spend_type, kind,
     sort_order, is_active, created_at)
SELECT md5('bi-category:' || v.code)::uuid, v.code, v.name_en, v.name_si, v.name_ta, v.icon_key,
       v.colour, NULL, 'EXCLUDED', 'INCOME', v.sort_order, true, now()
FROM (VALUES
    ('SALARY',        'Salary',        'වැටුප',          'சம்பளம்',          'ic_salary',        '#4CC38A', 101::smallint),
    ('BUSINESS',      'Business',      'ව්‍යාපාර',         'வணிகம்',           'ic_business',      '#E0A43C', 102::smallint),
    ('FREELANCE',     'Freelance',     'නිදහස් සේවා',     'ஃப்ரீலான்ஸ்',        'ic_freelance',     '#3FB6E8', 103::smallint),
    ('RENT_RECEIVED', 'Rent received', 'ලැබුණු කුලිය',    'பெற்ற வாடகை',      'ic_rent_received', '#D7A86E', 104::smallint),
    ('INTEREST',      'Interest',      'පොලිය',          'வட்டி',             'ic_interest',      '#9AA6FF', 105::smallint),
    ('GIFT_RECEIVED', 'Gift',          'තෑගි',            'பரிசு',             'ic_gift_received', '#FF8FAB', 106::smallint),
    ('REFUND',        'Refund',        'ආපසු ලැබීම',      'பணத்திருப்பம்',      'ic_refund',        '#5FD3B8', 107::smallint),
    ('OTHER_INCOME',  'Other income',  'වෙනත් ආදායම',    'பிற வருமானம்',     'ic_other_income',  '#A3A3B5', 108::smallint)
) AS v(code, name_en, name_si, name_ta, icon_key, colour, sort_order)
ON CONFLICT (code) DO NOTHING;
