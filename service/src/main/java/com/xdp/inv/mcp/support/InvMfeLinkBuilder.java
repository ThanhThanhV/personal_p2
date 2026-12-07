package com.xdp.inv.mcp.support;

import com.xdp.inv.mcp.config.InvMfeLinkProperties;
import com.xdp.inv.mcp.config.InvMfeLinkProperties.Entry;
import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvMfeConstants;
import com.xdp.inv.mcp.utils.InvMfeLinkUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * WHEN: sau khi chứng từ đã qua kiểm tenant/quyền đọc.
 * WHERE: link ngắn theo registry key cấu hình, không gắn URL môi trường vào DTO.
 * WHO: app lấy từ application YAML; link không cấp quyền và không chứa user/company/token.
 */
@Component
@EnableConfigurationProperties(InvMfeLinkProperties.class)
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvMfeLinkBuilder {
    private final InvMfeLinkProperties properties;
    private final String application;

    public InvMfeLinkBuilder(InvMfeLinkProperties properties,
                             @Value(InvMcpConstants.Properties.APPLICATION_NAME_VALUE) String application) {
        this.properties = properties;
        this.application = application;
    }

    /**
     * Chưa cấu hình hoặc loại chưa có màn MFE thì không công bố link giả.
     */
    public String build(String transaction, Long id, String code) {
        String name = key(transaction);
        Entry entry = name == null || properties.getMfeLinks() == null ? null : properties.getMfeLinks().get(name);
        return entry == null ? null :
                InvMfeLinkUtils.build(entry.registryKey(), entry.openMode(), application, id, code);
    }

    private String key(String transaction) {
        if (transaction == null) {
            return null;
        }
        return InvMfeConstants.TRANSACTION_LINKS.get(transaction);
    }
}
