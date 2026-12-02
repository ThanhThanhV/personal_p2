package com.xdp.inv.mcp;

import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.dto.InvToolResult.Status;
import com.xdp.inv.mcp.support.InvToolExecutor;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.mcpcenter.starter.context.McpUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.context.MessageSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvToolExecutorTest {
    private final TenantManager tenants = mock(TenantManager.class);
    private final ThreadLocal<String> tenant = new ThreadLocal<>();
    private InvToolExecutor executor;

    @Test
    void applicationNameComesFromApplicationYamlInsteadOfAJavaLiteral() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("language/message");

        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues(
                        "spring.config.location=classpath:application.yml",
                        "spring.profiles.active=mcp-config-test",
                        "spring.ai.mcp.server.enabled=true",
                        "APP_NAME=another-inv-app"
                )
                .withInitializer(
                        application -> application.getBeanFactory().registerSingleton("tenantManager", tenants))
                .withBean("messageSource", MessageSource.class, () -> messages)
                .withUserConfiguration(InvToolExecutor.class)
                .run(application -> {
                    assertThat(application).hasNotFailed();
                    InvToolExecutor configured = application.getBean(InvToolExecutor.class);
                    assertThatCode(() -> {
                        InvToolResult<String> result = McpUserContext.callWhere(user(Map.of("cid", 137)),
                                () -> configured.execute(RequestContext::getApplication));
                        assertThat(result.status()).isEqualTo(Status.SUCCESS);
                        assertThat(result.data()).isEqualTo("another-inv-app");
                    }).doesNotThrowAnyException();
                });
    }

    @BeforeEach
    void setUp() throws TenantNotFoundException {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("language/message");
        messages.setDefaultEncoding("UTF-8");
        executor = new InvToolExecutor(tenants, messages, "configured-test-app");
        when(tenants.getCurrentTenant()).thenReturn(tenant);
        doAnswer(call -> {
            tenant.set("tenant-" + call.getArgument(0, String.class));
            return null;
        }).when(tenants).setCurrentTenant(anyString());
        doAnswer(call -> {
            tenant.remove();
            return null;
        }).when(tenants).clear();
    }

    @AfterEach
    void clear() {
        tenant.remove();
        RequestContext.clear();
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void missingAssertionNeverCallsQueryOrTenantResolver() {
        AtomicBoolean called = new AtomicBoolean();
        InvToolResult<String> result = executor.execute(context -> {
            called.set(true);
            return "secret";
        });
        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        assertThat(result.data()).isNull();
        assertThat(called).isFalse();
        verifyNoInteractions(tenants);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "9223372036854775808", "abc"})
    void rejectsInvalidTenantWithoutTruncatingOrFallingBackToGroups(String cid) throws Exception {
        McpUserContext user = user(Map.of("cid", cid));
        InvToolResult<String> result =
                McpUserContext.callWhere(user, () -> executor.execute(context -> "secret"));
        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        verifyNoInteractions(tenants);
    }

    @Test
    void groupCompanyDoesNotReplaceMissingExplicitClaim() throws Exception {
        InvToolResult<String> result = McpUserContext.callWhere(user(Map.of()),
                () -> executor.execute(context -> "secret"));
        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        verifyNoInteractions(tenants);
    }

    @Test
    void usesVerifiedCompanyAndSubjectAndRestoresPreviousThreadContexts() throws Exception {
        tenant.set("previous");
        RequestContext.init("999", "unverified", "old-app", "UTC");
        Instant oldTime = RequestContext.current().getRequestTime();
        InvToolResult<String> result = McpUserContext.callWhere(user(Map.of("cid", 137)),
                () -> executor.execute(context -> {
                    assertThat(context).isSameAs(RequestContext.current());
                    assertThat(context.getCompanyId()).isEqualTo(137L);
                    assertThat(context.getRequester()).isEqualTo("verified-user");
                    assertThat(context.getApplication()).isEqualTo("configured-test-app");
                    assertThat(context.getTimezone().getId()).isEqualTo("Asia/Ho_Chi_Minh");
                    assertThat(tenant.get()).isEqualTo("tenant-137");
                    return "ok";
                }));
        assertThat(result.status()).isEqualTo(Status.SUCCESS);
        assertThat(tenant.get()).isEqualTo("previous");
        assertThat(RequestContext.current().getCompanyId()).isEqualTo(999L);
        assertThat(RequestContext.current().getRequester()).isEqualTo("unverified");
        assertThat(RequestContext.current().getRequestTime()).isEqualTo(oldTime);
    }

    @Test
    void failureIsLocalizedAndDoesNotLeakInternalErrorOrLeaveTenantBound() throws Exception {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
        InvToolResult<String> result = McpUserContext.callWhere(user(Map.of("cid", 137)),
                () -> executor.execute(context -> {
                    throw new IllegalStateException("password=do-not-leak SQL internal-host");
                }));
        assertThat(result.status()).isEqualTo(Status.UPSTREAM_UNAVAILABLE);
        assertThat(result.message()).contains("Dữ liệu Kho").doesNotContain("password", "SQL", "internal-host");
        assertThat(result.data()).isNull();
        assertThat(tenant.get()).isNull();
        assertThat(RequestContext.current().getCompanyId()).isNull();
    }

    @Test
    void tenantResolutionFailureRestoresPreviousTenant() throws Exception {
        tenant.set("previous");
        doThrow(new TenantNotFoundException("private-host")).when(tenants).setCurrentTenant("137");
        InvToolResult<String> result = McpUserContext.callWhere(user(Map.of("cid", 137)),
                () -> executor.execute(context -> "secret"));
        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        assertThat(tenant.get()).isEqualTo("previous");
    }

    @Test
    void expectedNoMatchRemainsDistinctFromEmptySuccess() throws Exception {
        InvToolResult<String> result = McpUserContext.callWhere(user(Map.of("cid", 137)),
                () -> executor.execute(context -> {
                    throw InvToolProblem.noMatch();
                }));
        assertThat(result.status()).isEqualTo(Status.NO_MATCH);
        assertThat(result.data()).isNull();
    }

    private McpUserContext user(Map<String, Object> claims) {
        return new McpUserContext("verified-user", List.of("company-999"), claims, Instant.now(),
                Instant.now().plusSeconds(60));
    }
}
