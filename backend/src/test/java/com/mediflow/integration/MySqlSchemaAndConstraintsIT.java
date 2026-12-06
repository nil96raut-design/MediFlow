package com.mediflow.integration;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.support.IntegrationTestFixtures;
import com.mediflow.support.MySqlTestcontainerSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MySqlSchemaAndConstraintsIT extends MySqlTestcontainerSupport {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private IntegrationTestFixtures fixtures;

    @Test
    void verifiesFlywayAppliedSchemaAndAllCoreRelationalTables() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE() ORDER BY table_name",
                String.class
        );
        assertThat(tables).contains(
                "hospitals", "users", "medicines", "hospital_medicine_policies",
                "inventory_batches", "stock_movements", "daily_consumptions", "alerts",
                "demand_forecasts", "redistribution_recommendations", "transfers",
                "transfer_batch_allocations", "transfer_receipts", "flyway_schema_history"
        );
    }

    @Test
    void enforcesRealMySqlCheckUniqueAndForeignKeyConstraints() {
        Hospital h = fixtures.createHospital("SQL-H1", "SQL Hospital 1", 19.07, 72.87);
        User pharm = fixtures.createUser(h.getId(), "sql-pharm@test.med", UserRole.PHARMACIST);
        Medicine m = fixtures.createMedicine("SQL-MED-1", "Paracetamol", "TABLET", "500mg", 20, 15);
        LocalDate today = LocalDate.now();
        InventoryBatch batch = fixtures.seedOpeningBatch(
                h.getId(), m.getId(), "SQL-B1", today.minusDays(10), today.plusDays(90), 50, pharm.getId()
        );

        // CHECK (quantity_on_hand >= 0) enforced directly by MySQL 8 InnoDB
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE inventory_batches SET quantity_on_hand = -1 WHERE id = ?", batch.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // CHECK (expiry_date > manufacture_date) enforced by MySQL 8
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO inventory_batches (hospital_id, medicine_id, batch_number, supplier_name, manufacturer_name, manufacture_date, expiry_date, initial_quantity, quantity_on_hand, unit_cost, status, version, received_at, created_at, updated_at) " +
                        "VALUES (?, ?, 'BAD-DATES', 'Sup', 'Mfg', ?, ?, 10, 10, 5.00, 'ACTIVE', 0, NOW(), NOW(), NOW())",
                h.getId(), m.getId(), today, today.minusDays(1)))
                .isInstanceOf(DataIntegrityViolationException.class);

        // UNIQUE (hospital_id, medicine_id, batch_number)
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO inventory_batches (hospital_id, medicine_id, batch_number, supplier_name, manufacturer_name, manufacture_date, expiry_date, initial_quantity, quantity_on_hand, unit_cost, status, version, received_at, created_at, updated_at) " +
                        "VALUES (?, ?, 'SQL-B1', 'Sup', 'Mfg', ?, ?, 10, 10, 5.00, 'ACTIVE', 0, NOW(), NOW(), NOW())",
                h.getId(), m.getId(), today.minusDays(10), today.plusDays(90)))
                .isInstanceOf(DataIntegrityViolationException.class);

        // CHECK (balance_after >= 0) on stock_movements
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO stock_movements (hospital_id, medicine_id, batch_id, movement_type, quantity_delta, balance_after, performed_by, created_at) " +
                        "VALUES (?, ?, ?, 'CONSUMPTION', -5, -1, ?, NOW())",
                h.getId(), m.getId(), batch.getId(), pharm.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // FOREIGN KEY hospital_id on inventory_batches
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO inventory_batches (hospital_id, medicine_id, batch_number, supplier_name, manufacturer_name, manufacture_date, expiry_date, initial_quantity, quantity_on_hand, unit_cost, status, version, received_at, created_at, updated_at) " +
                        "VALUES (999999, ?, 'ORPHAN', 'Sup', 'Mfg', ?, ?, 10, 10, 5.00, 'ACTIVE', 0, NOW(), NOW(), NOW())",
                m.getId(), today.minusDays(5), today.plusDays(90)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
