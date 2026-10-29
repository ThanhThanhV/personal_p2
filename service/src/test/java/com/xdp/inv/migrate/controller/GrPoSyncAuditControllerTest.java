package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationReferenceSupport;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;
import com.xdp.inv.migrate.service.grpo.GrPoSyncAuditService;
import com.xdp.lib.exceptions.GlobalExceptionHandler;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GrPoSyncAuditControllerTest {

    @Test
    void returnsFriendlyMissingColumnDetailThroughRealAuditServiceAndResponseEnvelope() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        GrPoMigrationReferenceSupport sources = mock(GrPoMigrationReferenceSupport.class);
        when(sources.sourceHeaders(eq(137L), any())).thenReturn(List.of(Map.of("code", "GR-01")));
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of())
                .thenThrow(new BadSqlGrammarException("audit", "private SQL",
                        new SQLException("ERROR: column \"method\" does not exist", "42703")));
        GrPoMigrationController controller = new GrPoMigrationController(new GrPoSyncAuditService(jdbc, sources),
                mock(GrPoRetryBatchService.class), mock(GrMigrationService.class));
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("language/message");
        messages.setDefaultEncoding("UTF-8");
        GlobalExceptionHandler handler = mock(GlobalExceptionHandler.class);
        when(handler.getPrefix()).thenReturn("SCM-INV");
        when(handler.getSeparate()).thenReturn("-");
        try (MockedStatic<MessageContext> messageContext = mockStatic(MessageContext.class);
             MockedStatic<StaticContextAccessor> context = mockStatic(StaticContextAccessor.class)) {
            messageContext.when(() -> MessageContext.getMessage(anyString()))
                    .thenAnswer(call -> messages.getMessage(call.getArgument(0), null,
                            call.getArgument(0), Locale.forLanguageTag("vi")));
            context.when(() -> StaticContextAccessor.getBean(GlobalExceptionHandler.class)).thenReturn(handler);
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
            mvc.perform(post("/migrate-data/gr-po/sync-audit")
                            .header("cid", "137").header("uid", "test")
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value(containsString("scm_inv_service.log_sync_data")))
                    .andExpect(jsonPath("$.message").value(containsString("Thiếu cột \"method\"")))
                    .andExpect(jsonPath("$.message").value(containsString("SQLSTATE 42703")))
                    .andExpect(jsonPath("$.message").value(containsString("GR-01")))
                    .andExpect(jsonPath("$.message").value(not(containsString("private SQL"))))
                    .andExpect(jsonPath("$.message").value(not(containsString("PSQLException"))));
        } finally {
            controller.shutdownExecutor();
        }
    }
}
