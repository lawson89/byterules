package io.byterules.demo.service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Demo service querying an in-memory H2 database so SQL inspection and injection-audit rules can
 * be demonstrated safely.
 */
public final class SqlQueryService {

    private static final String JDBC_URL = "jdbc:h2:mem:byterules_demo;DB_CLOSE_DELAY=-1";

    /** Creates the service and initializes the in-memory sample customer schema. */
    public SqlQueryService() {
        initializeSchema();
    }

    private void initializeSchema() {
        try (Connection conn = DriverManager.getConnection(JDBC_URL, "sa", "");
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS CUSTOMERS ("
                    + "id INT PRIMARY KEY, "
                    + "username VARCHAR(64), "
                    + "full_name VARCHAR(128), "
                    + "tier VARCHAR(32), "
                    + "notes VARCHAR(255))");
            stmt.execute("MERGE INTO CUSTOMERS (id, username, full_name, tier, notes) KEY(id) VALUES "
                    + "(1, 'alice', 'Alice Mercer', 'GOLD', 'Regular retail customer'), "
                    + "(2, 'bob', 'Bob Vance', 'ADMIN', 'Internal operations account'), "
                    + "(3, 'charlie', 'Charlie Chen', 'SILVER', 'API integration partner'), "
                    + "(4, 'diana', 'Diana Prince', 'PLATINUM', 'VIP treasury account')");
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to initialize H2 demo database", e);
        }
    }

    /** Queries sample customers by {@code usernameInput} using an intentionally unparameterized statement. */
    public ServiceOutcome findCustomersByUsername(String usernameInput) {
        String safeInput;
        if (usernameInput == null) {
            safeInput = "";
        } else {
            safeInput = usernameInput;
        }
        String sql = "SELECT id, username, full_name, tier, notes FROM CUSTOMERS WHERE username = '"
                + safeInput + "'";
        try (Connection conn = DriverManager.getConnection(JDBC_URL, "sa", "");
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            StringBuilder rows = new StringBuilder();
            int count = 0;
            while (rs.next()) {
                count++;
                rows.append("id=").append(rs.getInt("id"))
                        .append(" | username=").append(rs.getString("username"))
                        .append(" | name=").append(rs.getString("full_name"))
                        .append(" | tier=").append(rs.getString("tier"))
                        .append(" | notes=").append(rs.getString("notes"))
                        .append('\n');
            }
            if (count == 0) {
                rows.append("(0 rows matched)");
            }
            return new ServiceOutcome(
                    ServiceOutcome.Status.ALLOWED,
                    "Query executed (" + count + " row(s))",
                    "SQL: " + sql,
                    rows.toString().trim());
        } catch (SecurityException se) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.BLOCKED,
                    "Blocked by ByteRules",
                    se.getMessage(),
                    "SQL: " + sql);
        } catch (SQLException sqle) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "SQL execution error",
                    sqle.getMessage(),
                    "SQL: " + sql);
        }
    }
}
