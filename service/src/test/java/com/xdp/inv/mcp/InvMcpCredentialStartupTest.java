package com.xdp.inv.mcp;

import com.xdp.inv.mcp.config.InvMcpConfiguration;
import com.xdp.mcpcenter.starter.autoconfig.McpCenterAutoConfiguration;
import com.xdp.mcpcenter.starter.registration.RegistrationClient;
import io.modelcontextprotocol.server.McpSyncServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration;
import org.springframework.ai.mcp.server.webmvc.autoconfigure.McpServerStreamableHttpWebMvcAutoConfiguration;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Khởi động Spring thật để kiểm spring.factories và thứ tự xử lý trước auto-configuration.
 * Không scan Application, không mở DB/Kafka hoặc gửi request đăng ký tới gateway.
 */
class InvMcpCredentialStartupTest {

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t\n"})
    void missingOrBlankTokenDisablesAllMcpComponentsBeforeTheyAreCreated(String token) {
        try (ConfigurableApplicationContext context = start(DisabledRuntime.class, "classpath:mcp-config.yml",
                "true", "--MCPC_REG_TOKEN=" + token)) {
            assertDisabled(context);
            assertThat(context.getBeansOfType(McpSyncServer.class)).isEmpty();
            assertThat(context.getBeansOfType(RegistrationClient.class)).isEmpty();
            assertThat(context.containsBean("webMvcStreamableServerRouterFunction")).isFalse();
            assertThat(context.containsBean("mcpCenterUpstreamKeyFilter")).isFalse();
            assertThat(context.containsBean("enabledProbe")).isFalse();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"classpath:application.yml", "classpath:application-dev.yml",
            "classpath:application-beta.yml", "classpath:application-qas.yml", "classpath:application-prod.yml",
            "classpath:application-stavian.yml", "file:../deploy/config/application.yml"})
    void absentCredentialAllowsEachApplicationEntryPointToStart(String location) {
        try (ConfigurableApplicationContext context = start(DisabledRuntime.class, location,
                "true", "--MCPC_REG_TOKEN=")) {
            assertDisabled(context);
            assertThat(context.getBeansOfType(RegistrationClient.class)).isEmpty();
        }
    }

    @Test
    void suppliedTokenPreservesActivationAndRequiredUserSecurity() {
        try (ConfigurableApplicationContext context = start(EnabledRuntime.class, "classpath:mcp-config.yml",
                "true", "--MCPC_REG_TOKEN=test-registration-token")) {
            Environment environment = context.getEnvironment();
            assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isTrue();
            assertThat(environment.getProperty("mcpcenter.registry.enabled", Boolean.class)).isTrue();
            assertThat(environment.getProperty("mcpcenter.skills.enabled", Boolean.class)).isTrue();
            assertThat(context.containsBean("enabledProbe")).isTrue();
            assertSecurity(environment);
        }
    }

    @Test
    void boundRegistrationPropertyIsAlsoAcceptedWithoutAnEnvironmentToken() {
        try (ConfigurableApplicationContext context = start(EnabledRuntime.class, "classpath:mcp-config.yml",
                "true", "--MCPC_REG_TOKEN=", "--mcpcenter.registry.token=test-registration-token")) {
            assertThat(context.containsBean("enabledProbe")).isTrue();
        }
    }

    @Test
    void suppliedTokenDoesNotOverrideExplicitDisable() {
        try (ConfigurableApplicationContext context = start(DisabledRuntime.class, "classpath:mcp-config.yml",
                "false", "--MCPC_REG_TOKEN=test-registration-token")) {
            assertDisabled(context);
            assertThat(context.getBeansOfType(RegistrationClient.class)).isEmpty();
        }
    }

    @Test
    void suppliedTokenDoesNotBypassSecurityGuard() {
        assertThatThrownBy(() -> start(EnabledRuntime.class, "classpath:mcp-config.yml", "true",
                "--MCPC_REG_TOKEN=test-registration-token", "--mcpcenter.security.require-upstream-key=false"))
                .hasStackTraceContaining("mcpcenter.security.require-upstream-key");
    }

    private ConfigurableApplicationContext start(Class<?> source, String location, String enabled,
                                                 String... overrides) {
        String[] arguments = new String[overrides.length + 3];
        arguments[0] = "--spring.config.location=" + location;
        arguments[1] = "--spring.profiles.active=mcp-credential-test";
        arguments[2] = "--MCPC_ENABLED=" + enabled;
        System.arraycopy(overrides, 0, arguments, 3, overrides.length);
        return new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .registerShutdownHook(false)
                .run(arguments);
    }

    private void assertDisabled(ConfigurableApplicationContext context) {
        Environment environment = context.getEnvironment();
        assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isFalse();
        assertThat(environment.getProperty("mcpcenter.registry.enabled", Boolean.class)).isFalse();
        assertThat(environment.getProperty("mcpcenter.skills.enabled", Boolean.class)).isFalse();
        assertSecurity(environment);
    }

    private void assertSecurity(Environment environment) {
        assertThat(environment.getProperty("mcpcenter.security.require-upstream-key", Boolean.class)).isTrue();
        assertThat(environment.getProperty("mcpcenter.security.user-assertion.enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("mcpcenter.mcp.user-context-default")).isEqualTo("REQUIRED");
    }

    @Configuration(proxyBeanMethods = false)
    @Import({InvMcpConfiguration.class, EnabledProbe.class})
    static class EnabledRuntime {
    }

    @Configuration(proxyBeanMethods = false)
    @Import(EnabledRuntime.class)
    @ImportAutoConfiguration({McpCenterAutoConfiguration.class, McpServerAutoConfiguration.class,
            McpServerStreamableHttpWebMvcAutoConfiguration.class})
    static class DisabledRuntime {
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true")
    static class EnabledProbe {
        @Bean
        String enabledProbe() {
            return "enabled";
        }
    }
}
