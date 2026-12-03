package com.xdp.inv.mcp.config;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import org.apache.commons.logging.Log;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * WHEN: sau khi nạp application YAML, trước khi Spring xét điều kiện tạo bean MCP.
 * WHERE: chỉ các cờ server/registry/skills MCP; không sửa cấu hình nghiệp vụ.
 * WHO: token lấy từ cấu hình triển khai của chính ứng dụng, không tự cấp credential hoặc quyền user.
 *
 * <p>Chưa cấp token thì ứng dụng vẫn khởi động và không công bố endpoint MCP.
 * Sau khi cấp token và deploy/restart, giữ nguyên các cờ bật/tắt cùng guard bảo mật hiện hữu.</p>
 */
public final class InvMcpEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private final Log logger;

    public InvMcpEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.logger = logFactory.getLog(InvMcpEnvironmentPostProcessor.class);
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (StringUtils.hasText(environment.getProperty(InvMcpConstants.Properties.REGISTRATION_TOKEN))) {
            return;
        }

        String serverEnabled = InvMcpConstants.Properties.SERVER_PREFIX + "." + InvMcpConstants.Properties.ENABLED;
        boolean requested = environment.getProperty(serverEnabled, Boolean.class, false)
                || environment.getProperty(InvMcpConstants.Properties.REGISTRY_ENABLED, Boolean.class, false)
                || environment.getProperty(InvMcpConstants.Properties.SKILLS_ENABLED, Boolean.class, false);

        // Override trước auto-configuration để thiếu token không tạo transport hoặc registration không bảo vệ.
        environment.getPropertySources().addFirst(new MapPropertySource(
                InvMcpConstants.Properties.CREDENTIAL_PROPERTY_SOURCE,
                Map.of(serverEnabled, false,
                        InvMcpConstants.Properties.REGISTRY_ENABLED, false,
                        InvMcpConstants.Properties.SKILLS_ENABLED, false)));
        if (requested) {
            logger.warn(InvMcpConstants.Logs.MISSING_REGISTRATION_TOKEN);
        }
    }

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }
}
