package com.careflow.dto;

import com.careflow.domain.SlotStatus;
import java.time.OffsetDateTime;
import java.util.UUID;

public class SlotDto {
    private UUID id;
    private UUID doctorId;
    private OffsetDateTime startTime;
    private OffsetDateTime endTime;
    private SlotStatus status;

    public SlotDto() {}

    public SlotDto(UUID id, UUID doctorId, OffsetDateTime startTime, OffsetDateTime endTime, SlotStatus status) {
        this.id = id;
        this.doctorId = doctorId;
        this.startTime = startTime;
        this.endTime = endTime;
        this.status = status;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getDoctorId() {
        return doctorId;
    }

    public void setDoctorId(UUID doctorId) {
        this.doctorId = doctorId;
    }

    public OffsetDateTime getStartTime() {
        return startTime;
    }

    public void setStartTime(OffsetDateTime startTime) {
        this.startTime = startTime;
    }

    public OffsetDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(OffsetDateTime endTime) {
        this.endTime = endTime;
    }

    public SlotStatus getStatus() {
        return status;
    }

    public void setStatus(SlotStatus status) {
        this.status = status;
    }
}
