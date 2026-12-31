package fr.xephi.authme.datasource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke tests against disposable MySQL and PostgreSQL service instances.
 * These tests are enabled only when their connection URL environment variable is supplied.
 */
class DatabaseServerSmokeIT {

    @Test
    void shouldRequireConfiguredDatabaseServicesWhenRequested() {
        if (Boolean.parseBoolean(System.getenv("AUTHME_REQUIRE_DATABASE_SERVICES"))) {
            assertTrue(System.getenv("AUTHME_MYSQL_URL") != null
                    && System.getenv("AUTHME_MYSQL_URL").startsWith("jdbc:mysql:"),
                "CI requires a configured MySQL service URL");
            assertTrue(System.getenv("AUTHME_POSTGRES_URL") != null
                    && System.getenv("AUTHME_POSTGRES_URL").startsWith("jdbc:postgresql:"),
                "CI requires a configured PostgreSQL service URL");
            assertFalse(isBlank(System.getenv("AUTHME_MYSQL_USER")), "CI requires a MySQL username");
            assertFalse(isBlank(System.getenv("AUTHME_MYSQL_PASSWORD")), "CI requires a MySQL password");
            assertFalse(isBlank(System.getenv("AUTHME_POSTGRES_USER")), "CI requires a PostgreSQL username");
            assertFalse(isBlank(System.getenv("AUTHME_POSTGRES_PASSWORD")), "CI requires a PostgreSQL password");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Test
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    @EnabledIfEnvironmentVariable(named = "AUTHME_MYSQL_URL", matches = "jdbc:mysql:.*")
    void shouldConnectToMySqlAndExecuteQuery() throws Exception {
        assertSelectOne(
            System.getenv("AUTHME_MYSQL_URL"),
            System.getenv("AUTHME_MYSQL_USER"),
            System.getenv("AUTHME_MYSQL_PASSWORD"));
    }

    @Test
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    @EnabledIfEnvironmentVariable(named = "AUTHME_POSTGRES_URL", matches = "jdbc:postgresql:.*")
    void shouldConnectToPostgreSqlAndExecuteQuery() throws Exception {
        assertSelectOne(
            System.getenv("AUTHME_POSTGRES_URL"),
            System.getenv("AUTHME_POSTGRES_USER"),
            System.getenv("AUTHME_POSTGRES_PASSWORD"));
    }

    private static void assertSelectOne(String url, String username, String password) throws Exception {
        try (Connection connection = DriverManager.getConnection(url, username, password);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TEMPORARY TABLE authme_ci_smoke (id INTEGER PRIMARY KEY, label VARCHAR(32))");
            assertEquals(1, statement.executeUpdate("INSERT INTO authme_ci_smoke (id, label) VALUES (1, 'connected')"));
            try (ResultSet result = statement.executeQuery("SELECT label FROM authme_ci_smoke WHERE id = 1")) {
                if (!result.next()) {
                    throw new AssertionError("Database did not return the inserted smoke-test row");
                }
                assertEquals("connected", result.getString(1));
            }
            statement.execute("DROP TABLE authme_ci_smoke");
        }
    }
}
