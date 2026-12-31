# AuthMeReloaded testing guide

## Prerequisites

- JDK 17 for the baseline modules, JDK 21 for the 1.21 platform modules, and JDK 25 for the 26.x modules.
- The checked-in Maven Wrapper pins Maven 3.9.12; a separate Maven installation is not required.
- Network access is required on the first wrapper run to download Maven and dependencies.

## Unit and component tests

```sh
./scripts/test-unit.sh
```

The standard Surefire phase excludes `*IntegrationTest.java` classes so the fast unit and component suite stays separate from the Failsafe integration layer. JaCoCo instruments all modules active for the selected JDK and generates per-module reports. The final `authme-coverage` reactor module then writes a combined HTML/XML report to `authme-coverage/target/site/jacoco-aggregate/`.

## Integration tests

```sh
./scripts/test-integration.sh
```

The `integration-tests` profile uses Maven Failsafe to run classes named `*IntegrationTest.java` and `*IT.java`. `MySqlIntegrationTest` and `PostgreSqlIntegrationTest` use H2 to exercise database-dialect SQL behavior; the SQLite integration tests use SQLite. `DatabaseServerSmokeIT` separately verifies connectivity to live MySQL and PostgreSQL servers when their connection URLs are supplied.

To run the live database checks locally, use disposable databases and set:

```sh
export AUTHME_MYSQL_URL='jdbc:mysql://127.0.0.1:3306/authme_test'
export AUTHME_MYSQL_USER='authme'
export AUTHME_MYSQL_PASSWORD='replace-me'
export AUTHME_POSTGRES_URL='jdbc:postgresql://127.0.0.1:5432/authme_test'
export AUTHME_POSTGRES_USER='authme'
export AUTHME_POSTGRES_PASSWORD='replace-me'
./scripts/test-integration.sh
```

The smoke tests create a temporary table, insert a row, read it back, and drop it. When `AUTHME_REQUIRE_DATABASE_SERVICES=true`, the test setup fails if either database URL or any credential is missing. CI enables this setting and asserts that exactly two live database tests pass with zero skips.

## CI coverage

The Maven workflow runs the unit/component build on Java 17, 21, and 25. The Java 25 reactor includes all 15 application modules and uploads the aggregate JaCoCo report as a 30-day artifact. A separate Java 25 integration job provisions disposable MySQL 8.4 and PostgreSQL 17 services, runs the Failsafe suite, and verifies both live database smoke tests executed successfully.

The aggregate report includes the modules activated by the JDK used for the build. No coverage threshold is enforced until a stable baseline has been measured.

## Live Minecraft server tests

See [LIVE-SERVER-TESTS.md](LIVE-SERVER-TESTS.md) for the Paper, Folia, Spigot, BungeeCord, and Velocity startup checks. See [PLAYER-AUTHENTICATION-E2E.md](PLAYER-AUTHENTICATION-E2E.md) for the real-player authentication flow test.

Never point integration tests at production databases. Use disposable test databases and test-only credentials.
