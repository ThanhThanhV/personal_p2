package com.xdp.inv.mcp.config;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatCatalog;
import com.xdp.inv.mcp.dto.InvChatDocument;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvChatReports;
import com.xdp.inv.mcp.dto.InvChatStock;
import com.xdp.inv.mcp.dto.InvChatTrace;
import com.xdp.inv.mcp.dto.InvChatReference;
import com.xdp.inv.mcp.dto.InvToolResult;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Objects;

/**
 * Cùng cơ chế binding hint của các API hiện hữu; không thay cấu hình business/SDK.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
@RegisterReflectionForBinding({InvToolResult.class, InvToolResult.Status.class, InvChatPage.class,
        InvChatCatalog.MatchMode.class,
        InvChatCatalog.Context.class, InvChatCatalog.Item.class, InvChatCatalog.ItemMatches.class,
        InvChatCatalog.Storage.class, InvChatCatalog.StorageMatches.class,
        InvChatCatalog.Location.class,
        InvChatStock.class, InvChatStock.Row.class,
        InvChatDocument.Summary.class, InvChatDocument.Detail.class, InvChatDocument.Line.class,
        InvChatDocument.WorkScope.class, InvChatDocument.PostingState.class, InvChatDocument.Execution.class,
        InvChatDocument.Reference.class, InvChatReference.class, InvChatReference.Receipt.class,
        InvChatReports.Movement.class, InvChatReports.Movements.class,
        InvChatReports.Alert.class, InvChatReports.Alerts.class,
        InvChatTrace.Lot.class, InvChatTrace.Lots.class,
        InvChatTrace.Serial.class, InvChatTrace.Serials.class})
public class InvMcpConfiguration {
    /**
     * Kiểm cấu hình bảo vệ trước khi tạo singleton nghiệp vụ; không mở mạng hay truy vấn dữ liệu.
     */
    @Bean
    static BeanFactoryPostProcessor invMcpSecurityGuard(Environment environment) {
        return beanFactory -> {
            // Starter 1.0.1 tạo filter bên trong auto-registration; bật server riêng có thể thiếu bảo vệ.
            for (String property : new String[]{InvMcpConstants.Properties.REGISTRY_ENABLED,
                    InvMcpConstants.Properties.UPSTREAM_KEY_REQUIRED,
                    InvMcpConstants.Properties.USER_ASSERTION_ENABLED}) {
                if (!environment.getProperty(property, Boolean.class, false)) {
                    throw new IllegalStateException(InvMcpConstants.ConfigErrors.REQUIRED_PROPERTY.formatted(property));
                }
            }
            String endpoint = environment.getProperty(InvMcpConstants.Properties.SERVER_ENDPOINT);
            String protectedPath = environment.getProperty(InvMcpConstants.Properties.PROTECTED_PATH);
            if (endpoint == null || !Objects.equals(endpoint, protectedPath)) {
                throw new IllegalStateException(InvMcpConstants.ConfigErrors.ENDPOINT_MISMATCH);
            }
        };
    }
}
