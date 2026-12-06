package com.mediflow.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

/**
 * Base class for real MySQL 8 integration and acceptance tests executed by Maven Failsafe (*IT.java).
 * Executes actual Flyway migrations (V1..V5) and Hibernate schema validation against Testcontainers MySQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration-test")
public abstract class MySqlTestcontainerSupport {

    static final MySQLContainer<?> MYSQL_CONTAINER = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("mediflow_it")
            .withUsername("mediflow_it")
            .withPassword("mediflow_it")
            .withUrlParam("useSSL", "false")
            .withUrlParam("allowPublicKeyRetrieval", "true")
            .withUrlParam("serverTimezone", "UTC");

    static {
        try {
            MYSQL_CONTAINER.start();
        } catch (Throwable ex) {
            throw new IllegalStateException(
                    "BLOCKED: Docker Desktop / Docker Engine is required to execute real MySQL 8 Testcontainers integration tests.",
                    ex
            );
        }
    }

    @DynamicPropertySource
    static void configureMySqlDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL_CONTAINER::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL_CONTAINER::getUsername);
        registry.add("spring.datasource.password", MYSQL_CONTAINER::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    @Autowired
    protected DatabaseCleanupSupport databaseCleanupSupport;

    @BeforeEach
    void resetDatabaseBeforeTest() {
        databaseCleanupSupport.cleanAll();
    }

    @AfterEach
    void resetDatabaseAfterTest() {
        databaseCleanupSupport.cleanAll();
    }
}
