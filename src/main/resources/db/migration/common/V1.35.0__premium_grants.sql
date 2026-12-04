-- Premium grants (V1.35.0): a Super Admin turns Premium on for a customer from the admin dashboard,
-- for example after a payment was received, for a tester, or as a courtesy. One row per grant
-- (a period with a reason); every grant, extension and revocation is also written to the history
-- table with who did it and when. The server's settings list (moneyreserve.insights.premium.user-ids)
-- keeps working alongside. Additive only. Both tables go when the account is deleted (cascade);
-- an Insights-data erasure leaves them, since Premium belongs to the account.

CREATE TABLE IF NOT EXISTS budget_insights.bi_premium_grant (
    id          uuid                        NOT NULL,
    user_id     uuid                        NOT NULL,
    reason      varchar(32)                 NOT NULL,
    reference   varchar(120),
    starts_on   date                        NOT NULL,
    ends_on     date                        NOT NULL,
    created_at  timestamp(6) with time zone NOT NULL DEFAULT now(),
    created_by  uuid                        NOT NULL,
    revoked_at  timestamp(6) with time zone,
    revoked_by  uuid,
    CONSTRAINT pk_bi_premium_grant PRIMARY KEY (id),
    CONSTRAINT fk_bi_premium_grant_user FOREIGN KEY (user_id)
        REFERENCES budget_insights.bi_app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_bi_premium_grant_dates CHECK (ends_on >= starts_on)
);

CREATE INDEX IF NOT EXISTS ix_bi_premium_grant_user ON budget_insights.bi_premium_grant (user_id);

CREATE TABLE IF NOT EXISTS budget_insights.bi_premium_grant_event (
    id          uuid                        NOT NULL,
    grant_id    uuid                        NOT NULL,
    user_id     uuid                        NOT NULL,
    action      varchar(16)                 NOT NULL,
    reason      varchar(32)                 NOT NULL,
    reference   varchar(120),
    starts_on   date                        NOT NULL,
    ends_on     date                        NOT NULL,
    actor       uuid                        NOT NULL,
    at          timestamp(6) with time zone NOT NULL DEFAULT now(),
    CONSTRAINT pk_bi_premium_grant_event PRIMARY KEY (id),
    CONSTRAINT fk_bi_premium_grant_event_user FOREIGN KEY (user_id)
        REFERENCES budget_insights.bi_app_user (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS ix_bi_premium_grant_event_user ON budget_insights.bi_premium_grant_event (user_id);
