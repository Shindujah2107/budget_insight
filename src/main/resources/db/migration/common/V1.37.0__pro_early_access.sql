-- =====================================================================================
-- V1.37.0  Pro early access: every customer is Premium until a date
-- =====================================================================================
-- Launch without payments: while set and not past, every customer counts as Premium (Ask Mate's
-- full answers, What changed, ...). It lives on the budget policy row beside the What changed and
-- Ask MR switches, so it is drafted, published, audited and cached as they are (Admin › Budget
-- policy). NULL (the default) is off; admin Premium grants keep working either way. No data
-- changes. Additive and re-runnable.
-- =====================================================================================

ALTER TABLE budget_insights.bi_budget_policy ADD COLUMN IF NOT EXISTS pro_early_access_until date;
