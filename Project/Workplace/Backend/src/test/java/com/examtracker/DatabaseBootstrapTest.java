package com.examtracker;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
class DatabaseBootstrapTest {
    @Test
    void verifiesSchemaAndIdempotentMigration(@Autowired JdbcTemplate db, @Autowired Flyway flyway) {
        assertThat(db.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
        assertThat(db.queryForObject("SELECT setting_value FROM system_setting WHERE setting_key = ?",
                String.class, "collection.default_interval_days")).isEqualTo("7");
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }
}
