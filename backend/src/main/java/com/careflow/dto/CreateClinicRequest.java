package com.careflow.dto;

public record CreateClinicRequest(
        String name,
        String code,
        String contactEmail,
        String contactPhone
) {}
