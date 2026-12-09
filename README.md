# Spring Boot trading showcase

A work-in-progress backend using Java 17, Spring Boot, Spring Security, Spring Batch and PostgreSQL. Angular, Finnhub market data and trading operations have not yet been implemented.

## Deployment and Google sign-in

The example configuration runs the application on `127.0.0.1:8084`, behind the supplied nginx HTTPS proxy at `https://bunbun.freeboxos.fr:18084/`. Spring processes the proxy's forwarded headers so Google OAuth redirects use the public HTTPS address. Keep the application bound to loopback: forwarded headers must only be accepted from a trusted proxy. If nginx runs on another host or in another container, configure `APP_BIND_ADDRESS` and network access so that only the trusted proxy can reach the application.

1. Install Java 17 or later, Maven and PostgreSQL. Create a PostgreSQL database and user with permission to create tables.
2. In Google Cloud, configure the OAuth consent screen and create an OAuth client of type **Web application**. Add this exact authorized redirect URI:

   `https://bunbun.freeboxos.fr:18084/login/oauth2/code/google`

   Add test users if the consent screen is in testing mode. For local sign-in without nginx, also register `http://localhost:8084/login/oauth2/code/google`.
3. Copy `.env.example` to `.env` in the application working directory. Set `PG_USER`, `PG_PASSWORD`, `PG_HOST`, `PG_PORT`, `PG_DATABASE`, `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`. `APP_PORT=8084` matches the nginx upstream; the application defaults to `8080` if it is omitted. `FINNHUB_API_KEY` is reserved for the planned market data integration. Keep `.env` private.
4. Configure and start nginx using the supplied proxy configuration and a valid certificate for `bunbun.freeboxos.fr`. Ensure public TCP port 18084 reaches nginx and nginx can connect to `127.0.0.1:8084`.
5. Run `mvn spring-boot:run` from the directory containing `.env`. Start sign-in at `https://bunbun.freeboxos.fr:18084/oauth2/authorization/google`.

The Angular UI has not been built, so the root URL does not yet provide an application interface. After signing in, use `https://bunbun.freeboxos.fr:18084/api/me` to inspect the account.

Spring initializes application tables from `src/main/resources/schema.sql` at startup. The script uses `CREATE TABLE IF NOT EXISTS`, so it can be rerun; it does not migrate existing tables when their definitions change. Spring Batch also initializes its metadata schema.

## Current API

Google-authenticated users are created on their first API request with a starting balance of 100 euros.

- `GET /api/me` returns the signed-in user and balance.
- `GET /api/robots` lists the user's robots.
- `POST /api/robots` creates a robot, for example with `{"name":"My robot","canWrite":false}`. The response includes its bearer token, which is shown only once. Robots start with 100 euros.
- `DELETE /api/robots/{id}` deletes a robot owned by the user.
- `GET /api/robot/me` returns a robot's details when called with `Authorization: Bearer <token>`.

Browser requests that change data require Spring Security's CSRF token. Robot tokens are stored as SHA-256 hashes. The `canWrite` field is stored, but no robot write operations are implemented yet.

## Status and verification

Run `mvn test` to compile and run tests. There are currently no functional tests. Google sign-in and database initialization have not yet been verified against live services. The Angular UI, Finnhub WebSocket integration, stock prices, trading, robot write operations, and a Spring Batch job remain to be built. This project is not ready for production use.
