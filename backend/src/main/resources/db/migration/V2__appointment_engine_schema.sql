CREATE TABLE slots (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    doctor_id UUID NOT NULL REFERENCES doctors(id),
    start_time TIMESTAMP WITH TIME ZONE NOT NULL,
    end_time TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'AVAILABLE',
    version INT DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_slots_tenant ON slots(tenant_id);
CREATE INDEX idx_slots_doctor_time ON slots(doctor_id, start_time);

ALTER TABLE appointments ADD COLUMN slot_id UUID REFERENCES slots(id);
