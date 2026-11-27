package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.LogSyncDataRecord;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.workflow.support.RequestContextScope;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.LogSyncDataStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class LogSyncDataService {

    private static final Locale LOG_LOCALE = Locale.forLanguageTag("vi");
    private static final ResourceBundle LOG_MESSAGES = ResourceBundle.getBundle("language.message", LOG_LOCALE);

    private final ObjectMapper objectMapper;
    private final EntityManager entityManager;

    protected LogSyncDataService getLogSyncDataService() {
        return StaticContextAccessor.getBean(LogSyncDataService.class);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLog(LogSyncData log) {
        save(log);
    }

    @Async
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLogAsync(LogSyncData log) {
        save(log);
    }

    private void save(LogSyncData log) {
        log.ensureAuditFields();
        RequestContext auditContext = RequestContext.builder().companyId(log.getCompanyId())
                .requester(log.getUpdateBy()).requestTime(log.getModifiedDate()).build();
        // Flush trong scope để callback PreUpdate kế thừa không ghi null/sai người từ thread async.
        try (RequestContextScope ignored = RequestContextScope.open(auditContext)) {
            if (LogSyncDataStatus.ERROR.name().equals(log.getState())) {
                log.setMessageError(resolveVietnamese(log.getMessageError(), null));
            }
            // LogSyncData.of() cấp sẵn Snowflake ID nhưng để JPA tự khởi tạo version.
            // Persist log mới; chỉ merge log đã tồn tại hoặc detached.
            if (log.isNew()) {
                entityManager.persist(log);
            } else {
                entityManager.merge(log);
            }
            entityManager.flush();
        }
    }

    public static String errorMessage(Throwable failure) {
        Throwable root = ExceptionUtils.getRootCause(failure);
        Throwable source = failure instanceof BusinessException ? failure
                : root instanceof BusinessException ? root : failure;
        Object[] args = source instanceof BusinessException business ? business.getArgs() : null;
        if (source instanceof BusinessException business
                && ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid.getCode()
                .equals(business.getCode())) {
            // Guard quantity có nhánh đã render theo locale request; mã riêng giữ được key gốc khi ghi log.
            return resolveVietnamese(
                    ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid.getMsg(), args);
        }
        return resolveVietnamese(source.getMessage(), args);
    }

    private static String resolveVietnamese(String message, Object[] args) {
        if (message == null || message.isBlank()) {
            return message;
        }
        // Resolve trước khi rời request; async/callback không được phụ thuộc LocaleContextHolder.
        String translated = MessageContext.getMessage(message, args, LOG_LOCALE);
        if (message.equals(translated) && LOG_MESSAGES.containsKey(message)) {
            // Callback chưa khởi tạo locale động vẫn có bản dịch đóng gói trong service.
            return new MessageFormat(LOG_MESSAGES.getString(message), LOG_LOCALE)
                    .format(args == null ? new Object[0] : args);
        }
        return translated;
    }

    public void logProcess(RequestContext context,
                           String code,
                           String method,
                           String type,
                           Runnable runnable,
                           boolean throwOnError
    ) {
        Instant start = Instant.now();

        LogSyncData logSyncData = LogSyncData.of(
                context,
                code,
                method,
                type,
                LogSyncDataStatus.INIT.name()
        );

        try {
            runnable.run();
            logSyncData.setState(LogSyncDataStatus.SUCCESS.name());
        } catch (Exception e) {
            logSyncData.setState(LogSyncDataStatus.ERROR.name());
            logSyncData.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            logSyncData.setMessageError(errorMessage(e));
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));

            if (throwOnError) {
                throw e;
            }
        } finally {
            Instant end = Instant.now();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            // Goi qua async de tranh anh huong den luong chinh khi co loi xay ra
            getLogSyncDataService().saveLogAsync(logSyncData);
        }
    }

    public <H> LogSyncDataRecord<H> logProcess(RequestContext context,
                                               String code,
                                               String method,
                                               String type,
                                               Supplier<H> supplier,
                                               boolean throwOnError) {

        Instant start = Instant.now();
        LogSyncData logSyncData = LogSyncData.of(context, code, method, type, LogSyncDataStatus.INIT.name());

        H result = null;
        boolean hasError = false;

        try {
            result = supplier.get();

            if (result != null) {
                try {
                    logSyncData.setMessageError(objectMapper.writeValueAsString(result));
                } catch (Exception e) {
                    logSyncData.setMessageError("---> Serialize error: " + e.getMessage());
                }
            }

        } catch (Exception e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            logSyncData.setState(LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(errorMessage(e));
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));

            if (throwOnError) throw e;
        } finally {
            Instant end = Instant.now();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            if (!hasError) {
                logSyncData.setState(LogSyncDataStatus.SUCCESS.name());
            }

            // Đi qua Spring proxy để REQUIRES_NEW thực sự được áp dụng.
            getLogSyncDataService().saveLog(logSyncData);
        }

        return new LogSyncDataRecord<>(result, logSyncData);
    }

    public LogSyncDataRecord<Void> logProcessVoid(RequestContext context,
                                                  String code,
                                                  String method,
                                                  String type,
                                                  Runnable runnable,
                                                  boolean throwOnError) {
        return logProcess(context, code, method, type, () -> {
            runnable.run();
            return null;
        }, throwOnError);
    }

}
