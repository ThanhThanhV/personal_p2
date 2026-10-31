package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;
import com.xdp.inv.migrate.service.syncaudit.GrPoSyncAuditService;
import com.xdp.inv.migrate.service.syncaudit.SyncAuditRepository;
import com.xdp.inv.migrate.service.syncaudit.SyncAuditService;
import com.xdp.lib.exceptions.GlobalExceptionHandler;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

class SyncAuditControllerTest {

    @Test
    void exposesNewSearchHistoryTypesAndGrPoRoutesThroughStandardEnvelope() throws Exception {
        SyncAuditService service = mock(SyncAuditService.class);
        GrPoSyncAuditService grPo = mock(GrPoSyncAuditService.class);
        when(service.search(any(), any())).thenReturn(Map.of("content", List.of(Map.of("state", "SUCCESS"))));
        when(service.history(any(), any())).thenReturn(Map.of("content", List.of(Map.of("state", "ERROR"))));
        when(service.types(any(), anyInt(), anyInt())).thenReturn(Map.of("content", List.of(Map.of("type", "AUDIT"))));
        when(grPo.search(any(), any())).thenReturn(Map.of("content", List.of(Map.of("sync_state", "SYNCED"))));
        try (MockedStatic<MessageContext> messages = messages();
             MockedStatic<StaticContextAccessor> context = exceptionContext()) {
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new SyncAuditController(service, grPo)).build();
            mvc.perform(post("/migrate-data/sync-audit/search").header("cid", "137")
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data.content[0].state").value("SUCCESS"));
            mvc.perform(post("/migrate-data/sync-audit/history").header("cid", "137")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"codes\":[\"GR-1\"]}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].state").value("ERROR"));
            mvc.perform(get("/migrate-data/sync-audit/types").header("cid", "137").param("size", "10"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].type").value("AUDIT"));
            mvc.perform(post("/migrate-data/sync-audit/gr-po").header("cid", "137")
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].sync_state").value("SYNCED"));
        }
    }

    @Test
    void historyWithoutCodesReturnsVietnameseValidationErrorWithoutDatabaseRead() throws Exception {
        SyncAuditRepository repository = mock(SyncAuditRepository.class);
        try (MockedStatic<MessageContext> messages = messages();
             MockedStatic<StaticContextAccessor> context = exceptionContext()) {
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new SyncAuditController(
                    new SyncAuditService(repository), mock(GrPoSyncAuditService.class))).build();
            mvc.perform(post("/migrate-data/sync-audit/history").header("cid", "137")
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value(containsString("mã phiếu")));
            verifyNoInteractions(repository);
        }
    }

    @Test
    void removedGrPoSyncAuditRouteIsNoLongerMapped() throws Exception {
        GrPoMigrationController oldController = new GrPoMigrationController(
                mock(GrPoRetryBatchService.class), mock(GrMigrationService.class));
        SyncAuditService service = mock(SyncAuditService.class);
        GrPoSyncAuditService grPo = mock(GrPoSyncAuditService.class);
        try {
            MockMvc mvc = MockMvcBuilders.standaloneSetup(oldController,
                    new SyncAuditController(service, grPo)).build();
            mvc.perform(post("/migrate-data/gr-po/sync-audit").header("cid", "137")
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isNotFound());
            verifyNoInteractions(service, grPo);
        } finally {
            oldController.shutdownExecutor();
        }
    }

    private static MockedStatic<MessageContext> messages() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("language/message");
        source.setDefaultEncoding("UTF-8");
        MockedStatic<MessageContext> context = mockStatic(MessageContext.class);
        context.when(() -> MessageContext.getMessage(anyString()))
                .thenAnswer(call -> source.getMessage(call.getArgument(0), null,
                        call.getArgument(0), Locale.forLanguageTag("vi")));
        return context;
    }

    private static MockedStatic<StaticContextAccessor> exceptionContext() {
        GlobalExceptionHandler handler = mock(GlobalExceptionHandler.class);
        when(handler.getPrefix()).thenReturn("SCM-INV");
        when(handler.getSeparate()).thenReturn("-");
        MockedStatic<StaticContextAccessor> context = mockStatic(StaticContextAccessor.class);
        context.when(() -> StaticContextAccessor.getBean(GlobalExceptionHandler.class)).thenReturn(handler);
        return context;
    }
}
