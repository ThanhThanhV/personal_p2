package com.xdp.inv.service.pos;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.inv.model.pos.DoHeaderLog;
import com.xdp.inv.repository.DoHeaderLogRepo;
import com.xdp.lib.utils.MapperUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j

public class DoHeaderLogService {

    private final DoHeaderLogRepo doHeaderLogRepo;
    private final ObjectMapper objectMapper;

    /**
     * Lưu log request - luôn thực hiện bất kể transaction chính thành công hay thất bại
     * Sử dụng REQUIRES_NEW để đảm bảo có transaction riêng
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String logRequest(Long cid, String uid, DoHeaderDTO request, String type) {
        try {
            String requestId = UUID.randomUUID().toString();
            DoHeaderLog doHeaderLog = MapperUtils.map(request, DoHeaderLog.class);
            doHeaderLog.setRequestId(requestId);
            doHeaderLog.setCompanyId(cid);
            doHeaderLog.setUpdateBy(uid);
            doHeaderLog.setType(type);
            doHeaderLog.setDetailsData(request.getDetails() != null ? objectMapper.writeValueAsString(request.getDetails()) : null);
            doHeaderLog.setPaymentData(request.getPayment() != null ? objectMapper.writeValueAsString(request.getPayment()) : null);
            doHeaderLog.setProcessingStatus("pending");
            doHeaderLog.setId(null);
            doHeaderLog.setRawData(objectMapper.writeValueAsString(request));
            doHeaderLogRepo.save(doHeaderLog);
            log.info("Logged integration request with ID: {}, type: {}", requestId, type);
            return requestId;
        } catch (Exception e) {
            log.error("Failed to log integration request", e);
            // Vẫn trả về UUID để không làm gián đoạn flow chính
            return UUID.randomUUID().toString();
        }
    }

    /**
     * Cập nhật status thành công
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logSuccess(String requestId, Long doHeaderId) {
        try {
            doHeaderLogRepo.findByRequestId(requestId)
                    .ifPresent(log -> {
                        log.setProcessingStatus("SUCCESS");
                        log.setDoHeaderId(doHeaderId);
                        log.setModifiedDate(Instant.now());
                        doHeaderLogRepo.save(log);
                    });
        } catch (Exception e) {
            log.error("Failed to update success status for request: {}", requestId, e);
        }
    }

    /**
     * Cập nhật status thất bại
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logFailure(String requestId, String errorMessage, DoHeaderDTO request) {
        try {
            doHeaderLogRepo.findByRequestId(requestId)
                    .ifPresent(log -> {
                        log.setProcessingStatus("FAILED");
                        log.setErrorMessage(errorMessage);
                        log.setModifiedDate(Instant.now());
                        try {
                            log.setDetailsData(request.getDetails() != null ? objectMapper.writeValueAsString(request.getDetails()) : null);
                        } catch (JsonProcessingException e) {
//                            throw new RuntimeException(e);
                        }
                        doHeaderLogRepo.save(log);
                    });
        } catch (Exception e) {
            log.error("Failed to update failure status for request: {}", requestId, e);
        }
    }

}
