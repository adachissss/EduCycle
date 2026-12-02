package com.educycle.testing;

import org.testcontainers.mysql.MySQLContainer;

public final class MySqlTestDatabase {

    private MySqlTestDatabase() {
    }

    public static MySQLContainer create() {
        return new MySQLContainer("mysql:8.4")
                .withDatabaseName("educycle")
                .withUsername("educycle")
                .withPassword("educycle")
                .withUrlParam("connectionTimeZone", "UTC")
                .withUrlParam("forceConnectionTimeZoneToSession", "true");
    }
}
