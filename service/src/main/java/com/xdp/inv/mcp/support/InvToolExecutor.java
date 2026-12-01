package com.xdp.inv.mcp.support;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.dto.InvToolResult.Status;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.mcpcenter.starter.context.McpUserAccessDeniedException;
import com.xdp.mcpcenter.starter.context.McpUserContext;
import com.xdp.mcpcenter.starter.context.McpUserContextAbsentException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.function.Function;

/**
 * Biên chung cho MCP: xác thực → tenant → context → use case → khôi phục context.
 * Không đặt transaction ở đây: tenant phải được chọn trước khi service mở transaction.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvToolExecutor {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of(InvMcpConstants.BUSINESS_TIME_ZONE);

    private final TenantManager tenantManager;
    private final MessageSource messageSource;
    private final String applicationName;

    /**
     * Tên ứng dụng lấy trực tiếp từ spring.application.name của profile đang chạy.
     * Đặt tại constructor để thiếu cấu hình bị phát hiện lúc tạo bean, trước khi nhận tool call.
     */
    public InvToolExecutor(
            TenantManager tenantManager,
            MessageSource messageSource,
            @Value(InvMcpConstants.Properties.APPLICATION_NAME_VALUE) String applicationName
    ) {
        this.tenantManager = tenantManager;
        this.messageSource = messageSource;
        this.applicationName = applicationName;
    }

    /**
     * Chạy use case trong tenant/context đã xác thực, luôn khôi phục context và trả lỗi có cấu trúc không lộ nội bộ.
     */
    public <T> InvToolResult<T> execute(Function<RequestContext, T> query) {
        try {
            return new InvToolResult<>(Status.SUCCESS, null, withinContext(query));
        } catch (InvToolProblem problem) {
            return failure(problem.getStatus(), problem.getMessageKey());
        } catch (McpUserContextAbsentException | McpUserAccessDeniedException exception) {
            return failure(Status.FORBIDDEN, InvMcpConstants.Messages.DENIED);
        } catch (BusinessException exception) {
            // Giữ phân biệt lỗi nghiệp vụ với kết quả rỗng, không phát nội dung lỗi service ngoài ra chat.
            log.warn(InvMcpConstants.Logs.BUSINESS_REJECTED, exception.getCode());
            return failure(Status.BUSINESS_ERROR, InvMcpConstants.Messages.BUSINESS_ERROR);
        } catch (RuntimeException exception) {
            // Ghi vị trí lỗi nhưng không ghi exception message có thể chứa token/SQL từ upstream.
            log.error(InvMcpConstants.Logs.QUERY_FAILED, exception.getClass().getSimpleName(),
                    Arrays.toString(exception.getStackTrace()));
            return failure(Status.UPSTREAM_UNAVAILABLE, InvMcpConstants.Messages.UNAVAILABLE);
        }
    }

    private <T> T withinContext(Function<RequestContext, T> query) {
        McpUserContext user = McpUserContext.current();
        Long companyId = verifiedCompany(user);
        if (user.subject() == null || user.subject().isBlank()) {
            throw InvToolProblem.denied();
        }
        String previousTenant = tenantManager.getCurrentTenant().get();
        RequestContext previousContext = new RequestContext();
        BeanUtils.copyProperties(RequestContext.current(), previousContext);
        try {
            // Không dùng cid/curCid/X-TENANT từ request HTTP chưa được xác thực bởi assertion.
            tenantManager.setCurrentTenant(companyId.toString());
            RequestContext.clear();
            RequestContext context = RequestContext.init(companyId.toString(), user.subject(), applicationName,
                    BUSINESS_ZONE.getId());
            return query.apply(context);
        } catch (TenantNotFoundException exception) {
            throw InvToolProblem.denied();
        } finally {
            tenantManager.clear();
            if (previousTenant != null) {
                tenantManager.getCurrentTenant().set(previousTenant);
            }
            RequestContext.clear();
            BeanUtils.copyProperties(previousContext, RequestContext.current());
        }
    }

    private Long verifiedCompany(McpUserContext user) {
        Object claim = user.attr(InvMcpConstants.COMPANY_CLAIM);
        if (claim == null) {
            throw InvToolProblem.denied();
        }
        try {
            // Không truncate số thập phân/overflow và không chọn công ty đầu tiên từ danh sách group.
            long companyId = new BigDecimal(claim.toString()).longValueExact();
            if (companyId <= 0) {
                throw InvToolProblem.denied();
            }
            return companyId;
        } catch (NumberFormatException | ArithmeticException exception) {
            throw InvToolProblem.denied();
        }
    }

    private <T> InvToolResult<T> failure(Status status, String messageKey) {
        String message = messageSource.getMessage(messageKey, null, messageKey, LocaleContextHolder.getLocale());
        return new InvToolResult<>(status, message, null);
    }
}
