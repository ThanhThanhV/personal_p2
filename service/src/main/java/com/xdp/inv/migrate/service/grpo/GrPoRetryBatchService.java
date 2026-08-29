package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.constant.MigrationConstants;

import com.xdp.inv.migrate.dto.grpo.GrPoRetryBatchRequest;

import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Chạy từng GR qua proxy transaction của migration service để lỗi một phiếu không rollback phiếu khác. */
@Service
@RequiredArgsConstructor
@Slf4j
public class GrPoRetryBatchService {

    private static final int MAX_BATCH_SIZE = 500;
    private static final String TYPE_GR_PO = MigrationConstants.TransactionType.GR_PO;
    private static final String METHOD_RETRY_BATCH = MigrationConstants.MigrationMethod.RETRY_BATCH;

    private final GrPoMigrationService migrationService;
    private final LogSyncDataService logSyncDataService;

    public Map<String, Object> retry(RequestContext context, GrPoRetryBatchRequest request) {
        List<String> codes = normalizeCodes(request);
        Instant batchStarted = Instant.now();
        List<Map<String, Object>> details = new ArrayList<>(codes.size());
        int success = 0;
        int failed = 0;
        int skipped = 0;

        for (String code : codes) {
            Instant started = Instant.now();
            try {
                Map<String, Object> syncResult = migrationService.sync(context, code);
                Map<String, Object> detail = toDetail(code, syncResult,
                        Duration.between(started, Instant.now()).toMillis());
                details.add(detail);
                String status = String.valueOf(detail.get("status"));
                if (MigrationConstants.ResultState.SUCCESS.equals(status)) success++;
                else if ("SKIPPED".equals(status)) skipped++;
                else failed++;
            } catch (Exception exception) {
                Instant ended = Instant.now();
                String message = rootMessage(exception);
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("code", code);
                detail.put("status", "ERROR");
                detail.put("messageError", message);
                detail.put("stackTrace", ExceptionUtils.getStackTrace(exception));
                detail.put("timeElapsedMs", Duration.between(started, ended).toMillis());
                details.add(detail);
                failed++;
                saveFailureLog(context, code, started, ended, message, exception);
            }
        }

        long elapsed = Duration.between(batchStarted, Instant.now()).toMillis();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("total", codes.size());
        response.put("success", success);
        response.put("failed", failed);
        response.put("skipped", skipped);
        response.put("details", details);
        response.put("timeElapsedMs", elapsed);
        return response;
    }

    private List<String> normalizeCodes(GrPoRetryBatchRequest request) {
        if (request == null || request.getCodes() == null || request.getCodes().isEmpty()) {
            throw new IllegalArgumentException("codes must not be empty");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String code : request.getCodes()) {
            if (code != null && !code.isBlank()) unique.add(code.trim());
        }
        if (unique.isEmpty()) throw new IllegalArgumentException("codes must not be empty");
        if (unique.size() > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("A retry batch supports at most " + MAX_BATCH_SIZE + " vouchers");
        }
        return List.copyOf(unique);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toDetail(String code, Map<String, Object> syncResult, long elapsedMs) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", code);
        List<Map<String, Object>> sourceDetails = syncResult == null
                ? List.of() : (List<Map<String, Object>>) syncResult.getOrDefault("details", List.of());
        if (!sourceDetails.isEmpty()) {
            Map<String, Object> source = sourceDetails.getFirst();
            String sourceStatus = String.valueOf(source.getOrDefault("status", "success"));
            detail.put("status", sourceStatus.toUpperCase(Locale.ROOT));
            if (source.containsKey("message")) detail.put("message", source.get("message"));
        } else {
            detail.put("status", "SKIPPED");
            detail.put("message", "Voucher was not eligible for sync, not found, or already exists in INV");
        }
        detail.put("timeElapsedMs", elapsedMs);
        return detail;
    }

    private void saveFailureLog(RequestContext context, String code, Instant started, Instant ended,
                                String message, Exception exception) {
        LogSyncData syncLog = LogSyncData.of(context, code, METHOD_RETRY_BATCH, TYPE_GR_PO, "ERROR");
        syncLog.setStartDate(started);
        syncLog.setEndDate(ended);
        syncLog.setTimeSync(Duration.between(started, ended).toMillis() / 1000.0);
        syncLog.setStatus(ApplicationConstants.ENTITY_INACTIVE);
        syncLog.setMessageError(message);
        syncLog.setStackTrace(ExceptionUtils.getStackTrace(exception));
        try {
            logSyncDataService.saveLog(syncLog);
        } catch (Exception logException) {
            log.error("Cannot persist GR-PO retry failure log for companyId={}, code={}",
                    context.getCompanyId(), code, logException);
        }
    }

    private String rootMessage(Exception exception) {
        Throwable root = ExceptionUtils.getRootCause(exception);
        Throwable source = root == null ? exception : root;
        return source.getMessage() == null ? source.getClass().getSimpleName() : source.getMessage();
    }
}
