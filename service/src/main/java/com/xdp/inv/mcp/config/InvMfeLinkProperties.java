package com.xdp.inv.mcp.config;

import com.xdp.inv.mcp.constant.InvMfeConstants;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * Bind mfe-links theo YAML/env; không dùng remote URL hoặc token trong kết quả chat.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = InvMfeConstants.PREFIX)
public class InvMfeLinkProperties {
    private Map<String, Entry> mfeLinks = Map.of();

    public record Entry(String registryKey, String openMode) {
    }
}
