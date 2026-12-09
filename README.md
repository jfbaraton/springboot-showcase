# Spring Boot trading showcase

A work-in-progress backend for a stock trading showcase. The project uses Java 17, Spring Boot, Spring Security, Spring Batch and PostgreSQL. Angular, Finnhub market data and trading operations have not yet been implemented.

## Prerequisites

- Java 17 or later and Maven
- PostgreSQL with an existing database
- A Google OAuth client configured for a web application, with `http://localhost:8080/login/oauth2/code/google` as an authorized redirect URI

## Setup

1. Copy `.env.example` to `.env` in the project root.
2. Set `PG_USER`, `PG_PASSWORD`, `PG_HOST`, `PG_PORT` and `PG_DATABASE` for your PostgreSQL database. Set `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` from your Google OAuth client. `FINNHUB_API_KEY` is reserved for the planned market data integration.
3. Run `mvn spring-boot:run` from the project root and open `http://localhost:8080/oauth2/authorization/google` to sign in.

Spring initializes the application tables from `src/main/resources/schema.sql` on startup. The script uses `CREATE TABLE IF NOT EXISTS`, so it can be rerun; it does not migrate existing tables when their definitions change. Spring Batch also initializes its metadata schema. The database and user must already exist and the user needs permission to create tables.

## Current API

Google-authenticated users are created on their first API request with a starting balance of €100.

- `GET /api/me` returns the signed-in user and balance.
- `GET /api/robots` lists the user's robots.
- `POST /api/robots` creates a robot, for example with `{"name":"My robot","canWrite":false}`. The response includes its bearer token, which is shown only once. Robots start with €100.
- `DELETE /api/robots/{id}` deletes a robot owned by the user.
- `GET /api/robot/me` returns a robot's details when called with `Authorization: Bearer <token>`.

Browser requests that change data require Spring Security's CSRF token. Robot tokens are stored as SHA-256 hashes. The `canWrite` field is stored, but no robot write operations are implemented yet.

## Status and verification

Run `mvn test` to compile and run tests. There are currently no functional tests. Google sign-in and database initialization have not yet been verified against live services. The Angular UI, Finnhub WebSocket integration, stock prices, trading, robot write operations, and a Spring Batch job remain to be built. This project is not ready for production use.
