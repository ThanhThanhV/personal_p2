package com.xdp.inv.mcp;

import com.xdp.inv.mcp.config.InvMfeLinkProperties;
import com.xdp.inv.mcp.support.InvMfeLinkBuilder;
import com.xdp.inv.mcp.utils.InvMfeLinkUtils;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Link không phải grant; kiểm cấu hình thật, ID Long, encode và fail-soft khi chưa đăng ký MFE.
 */
class InvMfeLinkTest {
    @Test
    void configurationBindsRegistryKeyAndApplicationWithoutStaticGlobalResolver() {
        new ApplicationContextRunner().withUserConfiguration(InvMfeLinkBuilder.class)
                .withPropertyValues("spring.ai.mcp.server.enabled=true",
                        "spring.application.name=custom-app",
                        "mcpcenter.mfe-links.gr-detail.registry-key=registered-detail",
                        "mcpcenter.mfe-links.gr-detail.open-mode=dialog")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    InvMfeLinkBuilder builder = context.getBean(InvMfeLinkBuilder.class);
                    String link = builder.build("GR", Long.MAX_VALUE, "A+ &%/Đ");
                    URI uri = URI.create(link);
                    assertThat(uri.getScheme()).isEqualTo("mfe");
                    assertThat(uri.getHost()).isEqualTo("open");
                    Map<String, String> params = Arrays.stream(uri.getRawQuery().split("&"))
                            .map(pair -> pair.split("=", 2)).collect(Collectors.toMap(pair -> pair[0],
                                    pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
                    assertThat(params).containsEntry("registryKey", "registered-detail")
                            .containsEntry("id", Long.toString(Long.MAX_VALUE))
                            .containsEntry("refCode", "A+ &%/Đ").containsEntry("app", "custom-app")
                            .doesNotContainKeys("cid", "uid", "token", "remoteUrl", "module");
                    assertThat(builder.build("TRN", 1L, "X")).isNull();
                });
    }

    @Test
    void missingRegistryAndInvalidIdsNeverProduceCreationOrBrokenLinks() {
        InvMfeLinkBuilder builder = new InvMfeLinkBuilder(new InvMfeLinkProperties(), "app");
        assertThat(builder.build("GR", 1L, "X")).isNull();
        assertThat(InvMfeLinkUtils.build("key", null, "app", 0L, "X")).isNull();
        assertThat(InvMfeLinkUtils.build("key", null, "app", null, "X")).isNull();
        assertThat(InvMfeLinkUtils.build("key", "other", "app", 1L, "X")).isNull();
        assertThat(InvMfeLinkUtils.build("key", null, "app", 1L, "X"))
                .contains("openMode=dialog");
    }

    @Test
    void disabledMcpDoesNotRequireLinkDependenciesOrApplicationIdentity() {
        new ApplicationContextRunner().withUserConfiguration(InvMfeLinkBuilder.class)
                .withPropertyValues("spring.ai.mcp.server.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(InvMfeLinkBuilder.class));
    }
}
