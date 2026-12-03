# RupeeMate test server: Cloud Run + Neon

The API runs on Google Cloud Run in Singapore (`asia-southeast1`) and sleeps when nobody uses it.
The database is a free Neon Postgres in Singapore, which sleeps about 5 minutes after the last
connection. The first request after a quiet spell takes a few seconds; the app then shows
"Waking up the server…".

Everything runs in the Google Cloud project **rupeemate-test**, through the separate gcloud
profile **rupeemate**. The scripts in `scripts/cloudrun/` set both on every call, so nothing can
reach another project (such as carrygo-production) or change the default gcloud profile.

## What runs where

| Piece | Where | Notes |
|---|---|---|
| API | Cloud Run service `rupeemate-api` | 1 vCPU, 1 GiB, 0–2 instances, startup CPU boost, profile `cloudrun` |
| Database | Neon project `rupeemate`, Singapore | app and migrations both use the **direct** address (not `-pooler`) |
| Secrets | Secret Manager | `BI_JWT_SECRET`, `DEVICE_HASH_SALT`, `DB_PASSWORD`, `TEXTLK_API_TOKEN` |
| Timed jobs | Cloud Scheduler → `POST /internal/jobs/{name}` | Google identity token of `rupeemate-scheduler@…`, checked by the API |
| Image | Artifact Registry `rupeemate` (Singapore) | built by Cloud Build from this repo |

### Timed jobs (Asia/Colombo)

| Scheduler job | Calls | When |
|---|---|---|
| `rupeemate-retention` | `/internal/jobs/retention` | 02:15 daily (privacy purge: expired raw SMS samples and exports) |
| `rupeemate-aggregate-refresh` | `/internal/jobs/aggregate-refresh` | 02:45 daily (spending totals) |
| `rupeemate-bills` | `/internal/jobs/bills` | 07:15, 08:15, 09:15 (bill alerts; continues where it stopped) |

Under the `cloudrun` profile the in-process timers are off (`moneyreserve.insights.jobs.timers=false`)
and the message-type list refreshes on API requests (at most once a minute) instead of on a timer,
so an idle instance never wakes the database. Each job still takes the same Postgres advisory lock,
so two instances never run one job twice.

Note: Cloud Scheduler's free allowance is 3 jobs per **billing account**. If CarryGo's project on
the same billing account also has scheduler jobs, the extra ones cost about USD 0.10 a month each.

## One-time setup

1. **Neon**: create project `rupeemate`, region AWS Singapore (ap-southeast-1). Use the **direct**
   host (Connect → Connection pooling OFF; no `-pooler` in the host). Neon's pooler runs in
   transaction mode and drops the `search_path` that `currentSchema` sets, so the app's queries
   would fail with "relation … does not exist". As JDBC URLs:
   - `DB_URL=jdbc:postgresql://<direct-host>/<db>?sslmode=require&currentSchema=budget_insights`
   - `DB_DIRECT_URL` = the same (optional; defaults to `DB_URL`)
   - `DB_USERNAME=<neon user>`

   Postgres 18 works: Flyway 10.20 logs "Flyway upgrade recommended" (a warning only). The first
   start applies all migrations (about 45 s when run from Sri Lanka, much less from Singapore).
2. **Secrets**: `scripts/cloudrun/setup-secrets.sh`. It generates the JWT key and the device salt
   (never printed), then asks for the Neon password and the Text.lk token without echoing them.
3. **Deploy**: set the variables and run `scripts/cloudrun/deploy.sh`:
   ```bash
   export DB_URL=... DB_USERNAME=...
   export SUPER_ADMIN_PHONES=+9477xxxxxxx TEXTLK_SENDER_ID=RupeeMate
   export CORS_ALLOWED_ORIGINS=https://<admin-site>   # optional
   scripts/cloudrun/deploy.sh
   ```
   The first start runs all Flyway migrations on Neon (a few seconds). Check `<url>/actuator/health`.
4. **Scheduler**: `scripts/cloudrun/setup-scheduler.sh` (creates the scheduler service account,
   tells the API its audience, and creates or updates the 3 jobs).
5. **App**: put the Cloud Run URL in `eas.json` → `build.preview.env.EXPO_PUBLIC_API_URL` and build
   the preview APK.

## Day to day

```bash
scripts/cloudrun/rupeemate-test off      # close to the internet + pause jobs: Neon stays asleep
scripts/cloudrun/rupeemate-test on       # open again + resume jobs (about a minute)
scripts/cloudrun/rupeemate-test status
scripts/cloudrun/deploy.sh               # new version from the current checkout
```

Data stays in Neon while the server is off.

## Production settings checklist

- `SPRING_PROFILES_ACTIVE=cloudrun` (never `local`: it allows printing sign-in codes to the log).
- `SMS_PROVIDER=textlk`: the server will not start with the log sender outside local/test.
- `FORWARD_HEADERS_STRATEGY` is `native` in the cloudrun profile, so the sign-in limits count the
  phone's real address behind Google's front end.
- API docs stay off (`API_DOCS_ENABLED` unset).
- Budget alert: USD 5 on the rupeemate-test project, alerts at 50/90/100 %, credits excluded.

## Costs (free trial / free tier)

At test traffic everything fits in the free allowances: Cloud Run requests and CPU time, Cloud
Build minutes, Artifact Registry 0.5 GB, Secret Manager, and Neon's free plan. The free trial on
this billing account ends about 23 December 2026; after that the account must be upgraded (Google
may ask for a prepayment, kept as credit) or the test server moved.

## Admin privacy threshold (test server only)

The admin lists of shop names ("Not categorised yet", "Suggested by customers") only show a shop
once at least 5 different customers paid there or chose a category for it. On the test server, with
a handful of testers, deploy with `ADMIN_MERCHANT_MIN_CUSTOMERS=1 ./deploy.sh` so testers see their
own shops. Never lower it in production: a rare shop name can point at one person's spending.
