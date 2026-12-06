package com.mediflow.transfer.repository;

import com.mediflow.transfer.domain.TransferReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TransferReceiptRepository extends JpaRepository<TransferReceipt, Long> {

    Optional<TransferReceipt> findByIdempotencyKey(String idempotencyKey);

    List<TransferReceipt> findByTransferIdOrderByReceivedAtDescIdDesc(Long transferId);
}
