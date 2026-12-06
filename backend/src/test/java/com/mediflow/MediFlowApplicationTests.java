package com.mediflow;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class MediFlowApplicationTests {

    @Test
    void contextLoadsAndHibernateSchemaValidates() {
        // Verifies Flyway V1 migration and JPA entity validation pass cleanly
    }
}
