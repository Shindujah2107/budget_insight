-- Tracking start (V1.34.0): real accounting starts the day a customer first allows SMS insights.
-- Bank SMS dated before it are never stored as transactions; the last three months are read once
-- on the phone only to build a "starting picture": summary numbers (usual month, top categories,
-- bills spotted, suggested budget), never the messages. Additive only. Accounts that already have
-- data keep NULL (no cut-off), so nothing they recorded changes.

ALTER TABLE budget_insights.bi_app_user ADD COLUMN IF NOT EXISTS tracking_started_on date;

CREATE TABLE IF NOT EXISTS budget_insights.bi_starting_picture (
    user_id      uuid                        NOT NULL,
    built_at     timestamp(6) with time zone NOT NULL DEFAULT now(),
    period_from  date                        NOT NULL,
    period_to    date                        NOT NULL,
    summary      jsonb                       NOT NULL,
    CONSTRAINT pk_bi_starting_picture PRIMARY KEY (user_id)
);
