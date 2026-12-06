package com.mediflow.support;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MySqlFlywaySmokeIT extends MySqlTestcontainerSupport {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void executesAllFlywayMigrationsAgainstRealMySql8() {
        String dbVersion = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
        String activeDatabase = jdbcTemplate.queryForObject("SELECT DATABASE()", String.class);
        List<String> appliedVersions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank ASC",
                String.class
        );

        assertThat(dbVersion).startsWith("8.");
        assertThat(activeDatabase).isEqualTo("mediflow_it");
        assertThat(flyway.info().applied()).hasSize(5);
        assertThat(appliedVersions).containsExactly("1", "2", "3", "4", "5");
    }
}
