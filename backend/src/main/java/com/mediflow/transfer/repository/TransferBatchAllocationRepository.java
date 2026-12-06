package com.mediflow.transfer.repository;

import com.mediflow.transfer.domain.TransferBatchAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TransferBatchAllocationRepository extends JpaRepository<TransferBatchAllocation, Long> {

    List<TransferBatchAllocation> findByTransferIdOrderByExpiryDateAscIdAsc(Long transferId);
}
