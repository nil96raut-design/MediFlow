package com.careflow.domain;

import com.careflow.common.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "branches")
public class Branch extends BaseTenantEntity {

    @Column(name = "clinic_id", nullable = false)
    private UUID clinicId;

    @Column(nullable = false)
    private String name;

    @Column(name = "branch_code", nullable = false)
    private String branchCode;

    private String address;

    public Branch() {
        super();
    }

    public Branch(UUID tenantId, UUID clinicId, String name, String branchCode, String address) {
        super(tenantId);
        this.clinicId = clinicId;
        this.name = name;
        this.branchCode = branchCode;
        this.address = address;
    }

    public UUID getClinicId() {
        return clinicId;
    }

    public void setClinicId(UUID clinicId) {
        this.clinicId = clinicId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getBranchCode() {
        return branchCode;
    }

    public void setBranchCode(String branchCode) {
        this.branchCode = branchCode;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }
}
