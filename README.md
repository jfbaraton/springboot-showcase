# Spring Boot trading showcase

A work-in-progress backend using Java 17, Spring Boot, Spring Security, Spring Batch and PostgreSQL. The Angular client provides sign-in, order entry and robot account management. Finnhub WebSocket trades are recorded in USD and converted to EUR at a fixed rate.

## Deployment and Google sign-in

The example configuration runs the application on `127.0.0.1:8084`, behind the supplied nginx HTTPS proxy at `https://bunbun.freeboxos.fr:18084/`. Spring processes the proxy's forwarded headers so Google OAuth redirects use the public HTTPS address. Keep the application bound to loopback: forwarded headers must only be accepted from a trusted proxy. If nginx runs on another host or in another container, configure `APP_BIND_ADDRESS` and network access so that only the trusted proxy can reach the application.

1. Install Java 17 or later, Maven, Node.js, npm and PostgreSQL. Create a PostgreSQL database and user with permission to create tables.
2. In Google Cloud, configure the OAuth consent screen and create an OAuth client of type **Web application**. Add this exact authorized redirect URI:

   `https://bunbun.freeboxos.fr:18084/login/oauth2/code/google`

   Add test users if the consent screen is in testing mode. For local sign-in without nginx, also register `http://localhost:8084/login/oauth2/code/google`.
3. Copy `.env.example` to `.env` in the application working directory. Set `PG_USER`, `PG_PASSWORD`, `PG_HOST`, `PG_PORT`, `PG_DATABASE`, `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`. `APP_PORT=8084` matches the nginx upstream; the application defaults to `8080` if it is omitted. Set `FINNHUB_API_KEY` to enable the Finnhub WebSocket feed. Keep `.env` private.
4. Configure and start nginx using the supplied proxy configuration and a valid certificate for `bunbun.freeboxos.fr`. Ensure public TCP port 18084 reaches nginx and nginx can connect to `127.0.0.1:8084`.
5. Run `mvn spring-boot:run` from the directory containing `.env`. Start sign-in at `https://bunbun.freeboxos.fr:18084/oauth2/authorization/google`.

Open `https://bunbun.freeboxos.fr:18084/` for the Angular client.

Spring initializes application tables from `src/main/resources/schema.sql` at startup. The script uses `CREATE TABLE IF NOT EXISTS`, so it can be rerun; it does not migrate existing tables when their definitions change. Spring Batch also initializes its metadata schema.

## Running as a system service on Debian 13

The supplied systemd unit runs the packaged application independently of your SSH session, starts it at boot, and restarts it after a failure. It expects Java at `/usr/bin/java`, a `showcase` system account, and the application files under `/opt/springboot-showcase`. Complete the database, OAuth, and `.env` configuration above first.

From the project directory on the server:

1. Build the application, including the Angular client. This requires Java 17 or later, Maven, Node.js, npm, and access to the npm registry:

   ```bash
   mvn package -DskipTests
   ```

2. Create the service account and install the JAR. Create the account only if it does not already exist:

   ```bash
   sudo useradd --system --home-dir /opt/springboot-showcase --shell /usr/sbin/nologin showcase
   sudo install -d -o root -g showcase -m 750 /opt/springboot-showcase/target
   sudo install -o root -g showcase -m 640 target/showcase-0.0.1-SNAPSHOT.jar /opt/springboot-showcase/target/
   ```

3. Install your configured `.env` with restricted access. The application reads it from its working directory, `/opt/springboot-showcase`:

   ```bash
   sudo install -o root -g showcase -m 640 .env /opt/springboot-showcase/.env
   ```

   Keep `APP_BIND_ADDRESS=127.0.0.1` when nginx runs on the same server. Ensure PostgreSQL and nginx are configured and running as described above.

4. Stop any manually started instance first, so it does not occupy the port or compete for the Finnhub connection. Install and start the service:

   ```bash
   sudo install -m 644 deploy/springboot-showcase.service /etc/systemd/system/
   sudo systemctl daemon-reload
   sudo systemctl enable --now springboot-showcase
   sudo systemctl status springboot-showcase
   ```

View logs with `sudo journalctl -u springboot-showcase -f`. Use `sudo systemctl restart springboot-showcase` to restart it, or `sudo systemctl stop springboot-showcase` to stop it.

After changing the code, run `mvn package -DskipTests` again, repeat the JAR installation command from step 2, and restart the service. If the project version changes, update the JAR path in the unit as well, reinstall the unit, and run `sudo systemctl daemon-reload` before restarting. After changing `.env`, copy it again as in step 3 and restart the service.

## PostgreSQL setup

Connect as a PostgreSQL administrator with `psql`, then create a dedicated login and database (replace the example password). These commands are for a new installation; choose names matching `.env`.

```sql
CREATE ROLE showcase LOGIN PASSWORD 'replace-with-a-strong-password';
CREATE DATABASE showcase OWNER showcase;
```

Connect to the new database as the administrator and create a dedicated schema. Grant the application access and make it the default schema for this login:

```sql
\connect showcase
CREATE SCHEMA IF NOT EXISTS showcase AUTHORIZATION showcase;
GRANT CONNECT ON DATABASE showcase TO showcase;
GRANT USAGE, CREATE ON SCHEMA showcase TO showcase;
ALTER ROLE showcase IN DATABASE showcase SET search_path TO showcase;
```

Set `PG_USER=showcase`, `PG_PASSWORD` to the chosen password, and `PG_DATABASE=showcase` in `.env`; set the host and port for your PostgreSQL server. Restart existing application connections after changing the role's `search_path`. On startup, the application creates and owns its tables in this schema, including Spring Batch metadata, so it has the required table and sequence privileges. The login needs permission to create tables there on startup. The role and database creation commands are one-time setup; check whether they already exist before rerunning them.

## Current API

Google-authenticated users are created on their first API request with a starting balance of 100 euros.

- `GET /api/me` returns the signed-in user and balance.
- `GET /api/robots` lists the user's robots.
- `POST /api/robots` creates a robot, for example with `{"name":"My robot","canWrite":false}`. The response includes its bearer token, which is shown only once. Robots start with 100 euros.
- `DELETE /api/robots/{id}` deletes a robot owned by the user.
- `GET /api/robot/me` returns a robot's details when called with `Authorization: Bearer <token>`.

Browser requests that change data require Spring Security's CSRF token. Robot tokens are stored as SHA-256 hashes. The `canWrite` field is stored, but no robot write operations are implemented yet.

## Status and verification

Run `mvn test` to compile and run tests. There are currently no functional tests. Google sign-in and database initialization have not yet been verified against live services. A Spring Batch job remains to be built. This project is not ready for production use.

## Trading API (incomplete)

`POST /api/trades` and `POST /api/robot/trades` accept `{"symbol":"AAPL","side":"BUY","quantity":1}` (or `SELL`). Robot orders require a write-enabled token. Prices cannot be supplied by clients: the server requires a EUR price recorded in `stock_price_history` within the last minute and rejects orders if none is available. `GET /api/prices/{symbol}/history` returns up to 100 recorded prices. Call `/api/me` before placing a user order. Balances, holdings and transaction records update atomically.

The Finnhub feed stores stock trades in USD and EUR. Conversion uses the fixed rate 1 EUR = 1.08 USD; orders return HTTP 503 when no recent EUR price is available. Do not populate prices from untrusted sources. Transaction and holdings listing endpoints are not implemented yet.


## Building the Angular client

`mvn spring-boot:run` automatically runs `npm install` and `npm run build` in `frontend` before starting Spring Boot. Maven copies the resulting `frontend/dist/browser` files into the application's static resources, so the current client is served at `/`. The same steps run for `mvn package`. Node.js and npm must be on the PATH, and dependency installation requires npm registry access. Restart the application to rebuild after frontend changes; this is not a live-reload development server.

## Market feed

With FINNHUB_API_KEY set, the backend connects to Finnhub on startup, subscribes to the configured stock symbols and stores received trades in stock_price_history. It reconnects after disconnection. Each trade is recorded in USD and converted to EUR using 1 EUR = 1.08 USD, rounded to six decimal places. This fixed rate is not a live exchange rate. Some symbols may not be available on Finnhub or under your subscription; data arrives only when the provider sends trades. Finnhub permits one WebSocket connection per API key, so run only one feed instance per key. The feed does not replay trades missed during an outage.


### Automated trading windows

Open **Robot accounts**, create a write-enabled robot, then configure its ticker and
TradingWindow in **Trading bots**. Existing robots start paused. Save with Run bot
selected to enable evaluation. Refresh the page results to see purchases and sales.
Pausing suspends both entry and exit processing; changing settings preserves the
exit thresholds of an already open purchase. Robots with purchases cannot be removed,
so their ledger remains available.

The Spring Batch `tradingBots` job polls every five seconds. Each bot locks its account,
processes EUR observations in timestamp/ID order, and saves its cursor in the same
transaction as balance and position changes. A unique database index enforces one
open purchase. Old history validates momentum and updates an open position's peak;
only observations less than one minute old can execute purchases or sales. Late
observations older than the processed cursor are not replayed. Each poll processes
at most 2,000 observations per bot, catching up over subsequent polls.

Entry requires at least the configured minutes of nondecreasing prices and the
configured number of distinct prices (plateaus are allowed, declines are not).
The observation at or immediately before the window boundary proves duration.
Each purchase costs exactly EUR 1; fractional shares are recorded to 18 decimals.
Hotness is `(last window price / first window price - 1) * 100`.

Exit requires a pullback strictly greater than the trailing decrease from the peak
since purchase, while the current gain still meets the minimum sale gain. Thus 5
means a price at least 105% of the purchase price. Both parameter validation and
the execution rules prohibit sales below purchase price. Settings must satisfy
`(1 + minimumGain / 100) * (1 - trailingDecrease / 100) > 1`.

Completed purchase gain is `(sale price / purchase price - 1) * 100`. Open purchases
report -100% and EUR -1 under the requested unsold convention; these are provisional,
not mark-to-market valuations. Realized gain sums only closed positions. Final result
sums all purchase results. Proceeds use the price ratio on the EUR 1 stake with 12
decimal EUR precision, avoiding loss of small gains to cent rounding. Strategy trades
have their own `bot_purchase` ledger, separate from manual/API stock transactions.
The existing feed's fixed USD/EUR conversion remains in use.

Schema additions run through the existing `schema.sql` startup initialization.
The job is scheduled in-process; row locks and durable cursors serialize concurrent
processing, including across application instances. Failed bot transactions roll
back and are retried on the next poll; other bots continue and errors are logged.


### Historical window optimization

The Spring Batch job `windowOptimizer` performs simulations only. Start it explicitly
with `POST /api/window-optimizer` from an authenticated customer session (include the
CSRF token just as for other browser mutations). It returns HTTP 202 with an
`executionId`. Poll `GET /api/window-optimizer/{executionId}` until `COMPLETED`.
The optimizer has its own background worker and does not delay the live bot scheduler.
Only one optimization runs at a time per application instance; additional submissions
can return a failed execution, whose status is visible through the same endpoint.

The job reads the complete EUR history available at the start of its replay, ordered
by ticker, observation time, and ID. Future observations are excluded. EUR is the
same currency used by live bot execution; USD rows are not mixed into that history.
The history snapshot is held in memory during the run. There is no live-price age
restriction during historical simulation and no starting-account cash limit: each
simulated entry allocates EUR 1, with at most one open position per ticker/window.
No future observations influence an entry. A sale and a new purchase never occur
on the same observation. No balances, robot settings, or actual trade tables change.

The exhaustive grid uses minutes 1 through 30 inclusive, samples = minutes + 3,
minimum gain 1 through 15 inclusive in steps of 0.5, and trailing decrease 0.1 through
5 inclusive in steps of 0.1. Combinations failing the TradingWindow profit-safety
constraint are skipped. Entry signals are precomputed once per minute setting.

Only combinations with strictly positive final EUR gain are retained:

- `GET /api/window-optimizer/{executionId}/tickers` lists ticker coverage, positive
  combination counts, and each ticker's best final EUR gain. `*` is the combined scope.
- `GET /api/window-optimizer/{executionId}/results?ticker=AAPL&limit=100&offset=0`
  lists positive AAPL combinations, ranked by final EUR gain.
- Omit `ticker` (or use `ticker=*`) to get positive combinations across all tickers.
  The combined calculation includes unprofitable tickers before applying the filter.
- Advance `offset` to retrieve every result; `limit` accepts 1 through 500.

Each result stores all four parameters, purchases, sales, open purchases, realized
EUR gain, final EUR gain, gain percent, and average entry hotness. Final EUR gain is
realized gain minus EUR 1 for each unsold position. Gain percent is final gain divided
by total purchase stakes, times 100. Combined hotness averages over all purchases,
rather than averaging ticker averages. Unsold positions therefore contribute -100%
to the final result. No positions are forcibly sold at the end of history.

Results and snapshot coverage are stored in `window_optimizer_run`,
`window_optimizer_result`, and `window_optimizer_ticker`. Results are published
atomically and only available through the results endpoint after successful completion.


### Optimizer interface

After signing in, choose **Window optimizer** in the navigation (or open
`/?page=optimizer`). **Run optimizer** starts an asynchronous simulation. Progress
shows the current phase and ticker, evaluated combinations, and history coverage.
The percentage counts completed ticker/window evaluations plus combined summaries;
it stays below 100% until the batch job completes and publishes its results.

Recent runs remain selectable after reloading the page. Progress polls every two
seconds while a run is active. If the connection fails, use **Refresh status** to
resume monitoring. Completed runs show cards for every ticker and **All tickers**,
including explicit empty results when nothing was profitable. Select a card to view
all positive combinations in pages of 50, ranked by final EUR gain. The table includes
all window parameters, purchases, sales, open positions, hotness, realized and final
EUR gain, and gain as a percentage of invested stakes.

`window_optimizer_progress` commits independently of simulation results, so progress
is readable while the job's result transaction is running. `GET /api/window-optimizer`
lists the ten most recent runs. The existing status endpoint now includes progress.
Run frontend behavior tests with `npm test` from `frontend`.

The optimizer results support multi-select ticker cards, server-side sorting by sales
or gain/invested, and grouping by parameter combination. Select **Only settings
profitable for every selected ticker** to find shared profitable windows. The
profitable-tickers column counts positive results for that setting within the selected
tickers. Combined summary is selected separately. Existing optimizer runs work
without rerunning simulations. API results accept repeated `ticker` parameters,
`sort=sales|gain_percent|final_gain_eur|parameters`, `direction=asc|desc`, and
`sharedOnly=true|false`; returned rows include matching_tickers and result_count.
