package com.xdp.inv.service.pos;

import com.xdp.scm_inv.sdk.dto.pos.DoField;
import com.xdp.scm_inv.sdk.dto.pos.PosStatusEvent;
import com.xdp.inv.model.pos.DoHeader;
import com.xdp.inv.repository.DoHeaderRepo;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Service cập nhật trạng thái/lỗi cho DoHeader theo từng luồng tích hợp.
 * <p>
 * 2 nguồn gọi vào service này:
 * <p>
 * 1. Nội bộ scm-inv-service (warehouse):
 * PosInvService.publishEvent(PosStatusEvent)
 * → @TransactionalEventListener(AFTER_COMPLETION) fire sau khi TX cha commit/rollback
 * → update() chạy trong TX mới (REQUIRED) với connection mới từ pool
 * → Không có double-connection vì TX cha đã release connection trước khi event fire
 * <p>
 * 2. Cross-service qua Kafka topic erp.pos.status.update (invoice, payment, bom):
 * PosStatusHandler.process()
 * → gọi thẳng update() — Kafka consumer đã ở ngoài bất kỳ TX nào
 * → update() tạo TX mới bình thường
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PosStatusUpdateService {

    private final DoHeaderRepo doHeaderRepo;

    // ==================== Spring Event (nội bộ) ====================

    /**
     * Lắng nghe PosStatusEvent sau khi TX cha hoàn thành (commit hoặc rollback).
     * AFTER_COMPLETION: fire cả 2 trường hợp → phù hợp vì event mang status rõ ràng (SUCCESS/ERROR).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMPLETION)
    public void handleStatusEvent(PosStatusEvent event) {
        log.info("---> PosStatusUpdateService.handleStatusEvent() ---> billId={}, field={}, status={}",
                event.getBillId(), event.getField(), event.getStatus());
        update(event.getCompanyId(), event.getBillId(), event.getField(), event.getStatus(), event.getErrorMessage());
    }

    // ==================== Core update (dùng chung) ====================

    /**
     * Cập nhật status + error cho một luồng cụ thể trên DoHeader.
     * Gọi từ: handleStatusEvent() (Spring event) hoặc PosStatusHandler (Kafka).
     */
    @Transactional
    public void update(Long companyId, String billId, DoField field, String status, String errorMessage) {
        try {
            doHeaderRepo.findByCompanyIdAndBillId(companyId, billId).ifPresentOrElse(dh -> {
                applyToHeader(dh, field, status, errorMessage);
                doHeaderRepo.save(dh);
                log.info("---> PosStatusUpdateService.update() ---> saved: billId={}, field={}, status={}", billId, field, status);
            }, () -> log.warn("---> PosStatusUpdateService.update() ---> DoHeader not found: companyId={}, billId={}", companyId, billId));
        } catch (Exception e) {
            throw new BusinessException("Error PosStatusUpdateService.update(): " + e.getMessage());
        }
    }

    // ==================== private ====================

    private void applyToHeader(DoHeader dh, DoField field, String status, String error) {
        switch (field) {
            case WAREHOUSE -> {
                dh.setWarehouseStatus(status);
                dh.setWarehouseErrors(error);
            }
            case INVOICE -> {
                dh.setInvoiceStatus(status);
                dh.setInvoiceErrors(error);
            }
            case PAYMENT -> {
                dh.setPaymentStatus(status);
                dh.setPaymentErrors(error);
            }
            case BOM -> {
                dh.setBomStatus(status);
                dh.setBomErrors(error);
            }
        }
    }
}
