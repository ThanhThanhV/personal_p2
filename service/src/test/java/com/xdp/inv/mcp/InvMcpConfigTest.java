package com.xdp.inv.mcp;

import com.xdp.inv.mcp.config.InvMcpConfiguration;
import com.xdp.inv.mcp.tool.InvRequiredUserContextMeta;
import com.xdp.mcpcenter.starter.autoconfig.McpCenterAutoConfiguration;
import com.xdp.mcpcenter.starter.autoconfig.McpCenterStarterProperties;
import com.xdp.mcpcenter.starter.metadata.McpUserContextMeta;
import com.xdp.mcpcenter.starter.registration.RegistrationClient;
import io.modelcontextprotocol.server.McpSyncServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration;
import org.springframework.ai.mcp.server.webmvc.autoconfigure.McpServerStreamableHttpWebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;

class InvMcpConfigTest {

    @Test
    void refusesServerWithoutStarterSecurityFilters() {
        configuration("classpath:mcp-config.yml")
                .withUserConfiguration(InvMcpConfiguration.class)
                .withPropertyValues("spring.ai.mcp.server.enabled=true", "mcpcenter.registry.enabled=false")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasMessageContaining("mcpcenter.registry.enabled"));
    }

    @Test
    void refusesAnEndpointNotCoveredBySecurityFilters() {
        configuration("classpath:mcp-config.yml")
                .withUserConfiguration(InvMcpConfiguration.class)
                .withPropertyValues("MCPC_ENABLED=true", "spring.ai.mcp.server.streamable-http.mcp-endpoint=/other")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasMessageContaining("mcpcenter.expose.mcp-path"));
    }

    private ApplicationContextRunner configuration(String location) {
        // Chỉ nạp cấu hình: không scan Application, không kết nối DB/Kafka/gateway.
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=" + location,
                        "spring.profiles.active=mcp-config-test",
                        "MCPC_ENABLED=false");
    }

    @ParameterizedTest
    @ValueSource(strings = {"classpath:application.yml", "classpath:application-dev.yml",
            "classpath:application-beta.yml", "classpath:application-qas.yml", "classpath:application-prod.yml",
            "classpath:application-stavian.yml", "file:../deploy/config/application.yml"})
    void explicitMcpSwitchDisablesServerAndRegistrationForEveryEntryPoint(String location) {
        configuration(location)
                .withConfiguration(AutoConfigurations.of(McpCenterAutoConfiguration.class,
                        McpServerAutoConfiguration.class, McpServerStreamableHttpWebMvcAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Environment environment = context.getEnvironment();
                    assertThat(environment.getProperty("spring.ai.mcp.server.name")).isEqualTo("scm-inv-mcp");
                    assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isFalse();
                    assertThat(environment.getProperty("mcpcenter.registry.enabled", Boolean.class)).isFalse();
                    assertThat(context).doesNotHaveBean(McpSyncServer.class);
                    assertThat(context).doesNotHaveBean(RegistrationClient.class);
                    assertThat(context).doesNotHaveBean("webMvcStreamableServerRouterFunction");
                    assertThat(context).doesNotHaveBean("mcpCenterUpstreamKeyFilter");
                });
    }

    @Test
    void enabledConfigurationBindsGatewayRuntimeAndRequiredIdentity() {
        configuration("classpath:mcp-config.yml")
                .withPropertyValues("MCPC_ENABLED=true",
                        "MCPC_REG_URL=https://setup.example.test",
                        "MCPC_RUNTIME_URL=https://runtime.example.test",
                        "MCPC_REG_TOKEN=test-registration-token",
                        "MCPC_BASE_URL=https://inventory.example.test")
                .run(context -> {
                    Environment environment = context.getEnvironment();
                    McpCenterStarterProperties properties = Binder.get(environment)
                            .bind("mcpcenter", McpCenterStarterProperties.class).get();
                    assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isTrue();
                    assertThat(properties.registry().enabled()).isTrue();
                    assertThat(properties.registry().url()).isEqualTo("https://setup.example.test");
                    assertThat(properties.registry().runtimeUrl()).isEqualTo("https://runtime.example.test");
                    assertThat(properties.expose().baseUrl()).isEqualTo("https://inventory.example.test");
                    assertThat(properties.expose().mcpPath()).isEqualTo("/mcp");
                    assertThat(properties.security().requireUpstreamKey()).isTrue();
                    assertThat(properties.security().userAssertion().enabled()).isTrue();
                    assertThat(properties.mcp().userContextDefault()).isEqualTo("REQUIRED");
                    assertThat(environment.getProperty("spring.ai.mcp.server.instructions"))
                            .contains("WHEN", "WHERE", "WHO");
                });
    }

    @Test
    void runtimeUrlFallsBackToGatewayForCombinedDeployment() {
        configuration("classpath:mcp-config.yml")
                .withPropertyValues("MCPC_REG_URL=https://gateway.example.test")
                .run(context -> {
                    McpCenterStarterProperties properties = Binder.get(context.getEnvironment())
                            .bind("mcpcenter", McpCenterStarterProperties.class).get();
                    assertThat(properties.registry().runtimeUrl()).isEqualTo("https://gateway.example.test");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"classpath:application-dev.yml", "classpath:application-prod.yml",
            "file:../deploy/config/application.yml"})
    void runtimeEntryPointsUseProjectRegistrationFlagAndEnvironmentRoutes(String location) {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=" + location,
                        "spring.profiles.active=mcp-config-test",
                        "ROUTE_CONTEXT=https://dev-api.example.test/xdp",
                        "MCPC_REG_TOKEN=test-registration-token")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Environment environment = context.getEnvironment();
                    McpCenterStarterProperties properties = Binder.get(environment)
                            .bind("mcpcenter", McpCenterStarterProperties.class).get();
                    assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isTrue();
                    assertThat(environment.getProperty("mcpcenter.skills.enabled", Boolean.class)).isTrue();
                    assertThat(properties.registry().enabled()).isTrue();
                    assertThat(properties.registry().url()).isEqualTo("https://dev-api.example.test/xdp/mcp/gateway");
                    assertThat(environment.getProperty("mcpcenter.registry.runtime-url"))
                            .isEqualTo(properties.registry().url());
                    assertThat(properties.registry().runtimeUrl()).isEqualTo(properties.registry().url());
                    assertThat(properties.expose().baseUrl()).isEqualTo("https://dev-api.example.test/xdp/scm-inv");
                    assertThat(properties.registry().token()).isEqualTo("test-registration-token");
                    assertThat(properties.security().requireUpstreamKey()).isTrue();
                    assertThat(properties.security().userAssertion().enabled()).isTrue();
                    assertThat(properties.mcp().userContextDefault()).isEqualTo("REQUIRED");
                });
    }

    @Test
    void projectRegistrationFlagEnablesAllMcpComponentsTogether() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:mcp-config.yml",
                        "spring.profiles.active=mcp-config-test", "MCPC_REGISTRY_ENABLED=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Environment environment = context.getEnvironment();
                    assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isTrue();
                    assertThat(environment.getProperty("mcpcenter.registry.enabled", Boolean.class)).isTrue();
                    assertThat(environment.getProperty("mcpcenter.skills.enabled", Boolean.class)).isTrue();
                });
    }

    @Test
    void environmentCanDisableProjectRegistrationDefault() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:application-prod.yml",
                        "spring.profiles.active=mcp-config-test", "MCPC_REGISTRY_ENABLED=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Environment environment = context.getEnvironment();
                    assertThat(environment.getProperty("spring.ai.mcp.server.enabled", Boolean.class)).isFalse();
                    assertThat(environment.getProperty("mcpcenter.registry.enabled", Boolean.class)).isFalse();
                    assertThat(environment.getProperty("mcpcenter.skills.enabled", Boolean.class)).isFalse();
                });
    }

    @Test
    void enablingMcpWithoutRegistrationCredentialsFailsBeforeNetworkCall() {
        configuration("classpath:mcp-config.yml")
                .withConfiguration(AutoConfigurations.of(McpCenterAutoConfiguration.class))
                .withPropertyValues("MCPC_ENABLED=true", "MCPC_REG_URL=", "MCPC_REG_TOKEN=")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasStackTraceContaining("mcpcenter.registry.token"));
    }

    @Test
    void toolMetadataRequiresUserEvenWhenGatewayOverridesDefaults() throws ReflectiveOperationException {
        InvRequiredUserContextMeta metadata = InvRequiredUserContextMeta.class.getConstructor().newInstance();
        assertThat(metadata.getMeta()).containsEntry(McpUserContextMeta.META_KEY, McpUserContextMeta.REQUIRED);
    }
}
