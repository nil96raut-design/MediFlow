package com.mediflow.redistribution.dto;

import com.mediflow.redistribution.domain.RecommendationStatus;

import java.math.BigDecimal;
import java.time.Instant;

public final class RedistributionDtos {

    private RedistributionDtos() {}

    public record RecommendationResponse(
            Long id,
            Long donorHospitalId,
            String donorHospitalName,
            Long receiverHospitalId,
            String receiverHospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String dosageForm,
            String strength,
            String unitOfMeasure,
            int recommendedQty,
            int donorUsableStock,
            int donorSafetyStock,
            int donorProtectedStock,
            int donorSurplus,
            int eligibleBatchQty,
            int receiverUsableStock,
            int destinationTargetStock,
            int destinationDeficit,
            BigDecimal receiverDaysOfCover,
            BigDecimal distanceKm,
            BigDecimal priorityScore,
            boolean nearExpiryRescue,
            String fefoBatchSummary,
            String reasonSummary,
            RecommendationStatus status,
            Instant generatedAt,
            Instant expiresAt
    ) {}

    public record GenerateSummaryResponse(
            int recommendationsGenerated,
            int expiredPreviousCount,
            Instant generatedAt
    ) {}
}
