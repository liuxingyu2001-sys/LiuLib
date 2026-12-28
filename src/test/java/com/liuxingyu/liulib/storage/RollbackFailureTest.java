package com.liuxingyu.liulib.storage;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class RollbackFailureTest {
    @TempDir Path temp;

    private static Connection rejectRollback(Connection connection) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    if ("rollback".equals(method.getName())) throw new SQLException("rollback unavailable");
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
    }

    private static Void failAfterInsert(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO audit VALUES(1)");
        }
        throw new IllegalStateException("second step failed");
    }

    private static void verify(String url, Runnable run) throws SQLException {
        try (Connection check = DriverManager.getConnection(url); var sql = check.createStatement()) {
            sql.executeUpdate("CREATE TABLE audit(id INTEGER PRIMARY KEY)");
            var failure = assertThrows(IllegalStateException.class, run::run);
            assertEquals("rollback unavailable", failure.getSuppressed()[0].getMessage());
            try (var rs = sql.executeQuery("SELECT COUNT(*) FROM audit")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "enabling auto-commit after failed rollback commits the first write");
            }
        }
    }

    @Test
    void sqliteConnectionClosesWithoutImplicitCommit() throws Exception {
        Path db = temp.resolve("local.db");
        try (var sqlite = new Sqlite(new SqliteConfig(true, db.toString(), ""), db, Logger.getAnonymousLogger())) {
            assertTrue(sqlite.init());
            var field = Sqlite.class.getDeclaredField("driver");
            field.setAccessible(true);
            Driver delegate = (Driver) field.get(sqlite);
            field.set(sqlite, Proxy.newProxyInstance(Driver.class.getClassLoader(), new Class<?>[]{Driver.class},
                    (p, method, args) -> rejectRollback((Connection) method.invoke(delegate, args))));
            verify("jdbc:sqlite:" + db, () -> sqlite.transaction(RollbackFailureTest::failAfterInsert));
        }
    }

    @Test
    void mysqlTemplateDoesNotCommitBeforeReturningFailedConnection() throws Exception {
        String url = "jdbc:sqlite:" + temp.resolve("pool.db");
        try (var mysql = new MySql(SqlConfig.disabled(), Logger.getAnonymousLogger())) {
            var field = MySql.class.getDeclaredField("dataSource");
            field.setAccessible(true);
            field.set(mysql, new HikariDataSource() {
                @Override public Connection getConnection() throws SQLException {
                    return rejectRollback(DriverManager.getConnection(url));
                }
            });
            verify(url, () -> mysql.transaction(RollbackFailureTest::failAfterInsert));
        }
    }
}
