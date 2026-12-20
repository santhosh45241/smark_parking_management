package com.parking.database;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Manages JDBC connections, externalized configuration, and atomic database transactions.
 */
public final class DatabaseConnection {

    private static final String CLASSPATH_CONFIG = "/config.properties";
    private static final Path USER_CONFIG_PATH = Paths.get(
            System.getProperty("user.home"), ".smart-parking", "config.properties");

    private static volatile Properties cachedProperties;

    @FunctionalInterface
    public interface SqlWork<T> {
        T execute(Connection connection) throws SQLException;
    }

    private DatabaseConnection() {
    }

    public static synchronized void reloadConfig() {
        cachedProperties = loadProperties();
    }

    private static Properties getProperties() {
        Properties props = cachedProperties;
        if (props == null) {
            synchronized (DatabaseConnection.class) {
                props = cachedProperties;
                if (props == null) {
                    props = loadProperties();
                    cachedProperties = props;
                }
            }
        }
        return props;
    }

    private static Properties loadProperties() {
        Properties props = new Properties();
        try (InputStream is = DatabaseConnection.class.getResourceAsStream(CLASSPATH_CONFIG)) {
            if (is != null) {
                props.load(is);
            }
        } catch (IOException ignored) {
        }

        if (Files.exists(USER_CONFIG_PATH)) {
            try (InputStream is = Files.newInputStream(USER_CONFIG_PATH)) {
                props.load(is);
            } catch (IOException ignored) {
            }
        }

        overrideFromEnv(props, "PARKING_DB_HOST", "db.host");
        overrideFromEnv(props, "PARKING_DB_PORT", "db.port");
        overrideFromEnv(props, "PARKING_DB_NAME", "db.name");
        overrideFromEnv(props, "PARKING_DB_USER", "db.user");
        overrideFromEnv(props, "PARKING_DB_PASSWORD", "db.password");

        overrideFromSysProp(props, "parking.db.host", "db.host");
        overrideFromSysProp(props, "parking.db.port", "db.port");
        overrideFromSysProp(props, "parking.db.name", "db.name");
        overrideFromSysProp(props, "parking.db.user", "db.user");
        overrideFromSysProp(props, "parking.db.password", "db.password");
        return props;
    }

    private static void overrideFromSysProp(Properties props, String sysKey, String propKey) {
        String value = System.getProperty(sysKey);
        if (value != null && !value.isBlank()) {
            props.setProperty(propKey, value);
        }
    }

    private static void overrideFromEnv(Properties props, String envKey, String propKey) {
        String value = System.getenv(envKey);
        if (value != null) {
            props.setProperty(propKey, value);
        }
    }

    public static String getHost() {
        return getProperties().getProperty("db.host", "localhost").trim();
    }

    public static String getPort() {
        return getProperties().getProperty("db.port", "3306").trim();
    }

    public static String getDatabaseName() {
        return getProperties().getProperty("db.name", "parking_management").trim();
    }

    public static String getUser() {
        return getProperties().getProperty("db.user", "root").trim();
    }

    public static String getPassword() {
        return getProperties().getProperty("db.password", "");
    }

    public static String getJdbcParams() {
        String configured = getProperties().getProperty("db.params");
        if (configured != null && !configured.isBlank()) {
            String host = getHost();
            boolean isRemote = !"localhost".equalsIgnoreCase(host) && !"127.0.0.1".equals(host);
            if (isRemote && configured.contains("useSSL=false") && !Boolean.getBoolean("parking.db.forceNoSsl")) {
                return "useSSL=true&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata";
            }
            return configured;
        }
        return "useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata&createDatabaseIfNotExist=true";
    }

    public static String getJdbcUrl() {
        String envUrl = System.getenv("PARKING_DB_URL");
        if (envUrl != null && !envUrl.isBlank()) {
            return envUrl.trim();
        }
        return String.format("jdbc:mysql://%s:%s/%s?%s",
                getHost(), getPort(), getDatabaseName(), getJdbcParams());
    }

    public static String getServerUrl() {
        return String.format("jdbc:mysql://%s:%s/?%s",
                getHost(), getPort(), getJdbcParams());
    }

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(getJdbcUrl(), getUser(), getPassword());
    }

    public static Connection getServerConnection() throws SQLException {
        return DriverManager.getConnection(getServerUrl(), getUser(), getPassword());
    }

    /**
     * Executes database work atomically inside a JDBC transaction.
     */
    public static <T> T inTransaction(SqlWork<T> work) throws SQLException {
        try (Connection conn = getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                T result = work.execute(conn);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    ex.addSuppressed(rollbackEx);
                }
                throw ex;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException ignored) {
                }
            }
        }
    }

    /**
     * Persists database connection settings into user home config file without touching source files.
     */
    public static void saveUserDbConfig(String host, String port, String dbName, String user, String password)
            throws IOException {
        Properties props = new Properties();
        if (Files.exists(USER_CONFIG_PATH)) {
            try (InputStream is = Files.newInputStream(USER_CONFIG_PATH)) {
                props.load(is);
            }
        }
        props.setProperty("db.host", host.trim());
        props.setProperty("db.port", port.trim());
        props.setProperty("db.name", dbName.trim());
        props.setProperty("db.user", user.trim());
        props.setProperty("db.password", password == null ? "" : password);

        Files.createDirectories(USER_CONFIG_PATH.getParent());
        try (OutputStream os = Files.newOutputStream(USER_CONFIG_PATH)) {
            props.store(os, "Smart Parking Lot Management System - User Overrides");
        }
        reloadConfig();
    }

    public static String getUserProperty(String key, String defaultValue) {
        return getProperties().getProperty(key, defaultValue);
    }

    public static void saveUserProperty(String key, String value) throws IOException {
        Properties props = new Properties();
        if (Files.exists(USER_CONFIG_PATH)) {
            try (InputStream is = Files.newInputStream(USER_CONFIG_PATH)) {
                props.load(is);
            }
        }
        props.setProperty(key, value == null ? "" : value);
        Files.createDirectories(USER_CONFIG_PATH.getParent());
        try (OutputStream os = Files.newOutputStream(USER_CONFIG_PATH)) {
            props.store(os, "Smart Parking Lot Management System - User Overrides");
        }
        reloadConfig();
    }

    public static boolean testConnection() {
        try (Connection conn = getConnection()) {
            return conn != null && conn.isValid(3);
        } catch (SQLException e) {
            return false;
        }
    }
}
