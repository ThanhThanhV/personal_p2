package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.model.LogSyncData;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.assertj.core.api.Assertions.assertThatCode;

class GRLegacyPoCancellationTest {

    private final GRDocumentHandlerV2 handler = new GRDocumentHandlerV2(mock(GrPoRefService.class));

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void restoredLegacyAutoReceiptCanBeCancelledWithOrWithoutPoSource(boolean sourceExists) {
        InvHeaderDTO snapshot = legacy();
        List<GrHeaderDTO> sources = sourceExists
                ? List.of(GrHeaderDTO.builder().code("GR-OLD").syncAuto(true).build()) : List.of();
        assertThat(handler.autoCancellationCodes(Set.of("GR-OLD"), sources, List.of(snapshot)))
                .containsExactly("GR-OLD");
        snapshot.setCode("CANCEL-GR-OLD");
        snapshot.setRefCode("GR-OLD");
        snapshot.setRefType("DOCUMENT-CANCEL");
        assertThat(handler.autoCancellationCodes(Set.of("GR-OLD"), sources, List.of(snapshot)))
                .containsExactly("GR-OLD");
    }

    @Test
    void missingSourceKeepsAnExplicitManualSyncMode() {
        InvHeaderDTO snapshot = legacy();
        snapshot.setData(Map.of(ApplicationConstants.GR_PO_SYNC_AUTO, false));
        assertThat(handler.autoCancellationCodes(Set.of("GR-OLD"), List.of(), List.of(snapshot))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANUAL", "OTHER_SOURCE", "OTHER_APP", "NO_SNAPSHOT"})
    void missingSourceCannotExpandManualReceiptOrAnotherAppsScope(String scenario) {
        InvHeaderDTO snapshot = legacy();
        if ("MANUAL".equals(scenario)) {
            snapshot.setData(Map.of(ApplicationConstants.GR_PO_MANUAL, true));
        } else if ("OTHER_SOURCE".equals(scenario)) {
            snapshot.setData(Map.of(ApplicationConstants.GR_PO_SOURCE_CODE, "GR-OTHER"));
        } else if ("OTHER_APP".equals(scenario)) {
            snapshot.setApplication("scm-inv-service");
        }
        List<InvHeaderDTO> snapshots = "NO_SNAPSHOT".equals(scenario) ? List.of() : List.of(snapshot);
        assertThatThrownBy(() -> handler.autoCancellationCodes(Set.of("GR-OLD"), List.of(), snapshots))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void missingPoSourceStillReleasesUsageAndCallsPoCancellationAfterInventoryCommit() {
        SharedGrHeaderAPI grApi = mock(SharedGrHeaderAPI.class);
        SharedRefUsagePoAPI usageApi = mock(SharedRefUsagePoAPI.class);
        PoReceivingBalanceService balances = mock(PoReceivingBalanceService.class);
        ReflectionTestUtils.setField(handler, "grHeaderApi", grApi);
        ReflectionTestUtils.setField(handler, "refUsagePoApi", usageApi);
        ReflectionTestUtils.setField(handler, "receivingBalanceService", balances);
        ReflectionTestUtils.setField(handler, "integrationService", mock(IntegrationService.class));
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO cancel = legacy();
        cancel.setRefType("DOCUMENT-CANCEL");
        cancel.setRefCode("GR-OLD");
        cancel.setCode("CANCEL-GR-OLD");
        DocumentResult result = new DocumentResult();
        result.getPoRefUsages().add(RefUsagePoDTO.builder().sourceCode("GR-OLD").targetCode("GR-OLD").build());
        when(grApi.getByCodes(context, Set.of("GR-OLD"))).thenReturn(List.of());

        handler.afterInventoryCommitted(context, List.of(cancel), result);

        InOrder ordered = inOrder(usageApi, grApi, balances);
        ordered.verify(usageApi).releaseOther(context, result.getPoRefUsages());
        ordered.verify(grApi).cancelDataWithInvAndFM(context, Set.of("GR-OLD"));
        ordered.verify(balances).syncFromGrHeaderCodes(context, Set.of("GR-OLD"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOOKUP_SOURCE", "RELEASE_USAGE", "CANCEL_GR_FM", "SYNC_BALANCE"})
    void everyPoCallbackFailureIsLoggedWithStageAndDocumentsWithoutFailingInventory(String stage) {
        SharedGrHeaderAPI grApi = mock(SharedGrHeaderAPI.class);
        SharedRefUsagePoAPI usageApi = mock(SharedRefUsagePoAPI.class);
        PoReceivingBalanceService balances = mock(PoReceivingBalanceService.class);
        CapturedLogs logs = new CapturedLogs();
        ReflectionTestUtils.setField(handler, "grHeaderApi", grApi);
        ReflectionTestUtils.setField(handler, "refUsagePoApi", usageApi);
        ReflectionTestUtils.setField(handler, "receivingBalanceService", balances);
        ReflectionTestUtils.setField(handler, "logSyncDataService", logs);
        ReflectionTestUtils.setField(handler, "integrationService", mock(IntegrationService.class));
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO cancel = legacy();
        cancel.setRefType("DOCUMENT-CANCEL");
        cancel.setRefCode("GR-OLD");
        cancel.setCode("CANCEL-GR-OLD");
        DocumentResult result = new DocumentResult();
        result.getPoRefUsages().add(RefUsagePoDTO.builder().sourceCode("GR-OLD").targetCode("GR-OLD").build());
        when(grApi.getByCodes(context, Set.of("GR-OLD"))).thenReturn(List.of());
        IllegalStateException failure = new IllegalStateException("PO unavailable at " + stage);
        switch (stage) {
            case "LOOKUP_SOURCE" -> when(grApi.getByCodes(context, Set.of("GR-OLD"))).thenThrow(failure);
            case "RELEASE_USAGE" -> doThrow(failure).when(usageApi).releaseOther(context, result.getPoRefUsages());
            case "CANCEL_GR_FM" -> doThrow(failure).when(grApi).cancelDataWithInvAndFM(context, Set.of("GR-OLD"));
            case "SYNC_BALANCE" -> doThrow(failure).when(balances).syncFromGrHeaderCodes(context, Set.of("GR-OLD"));
            default -> throw new IllegalArgumentException(stage);
        }

        assertThatCode(() -> handler.afterInventoryCommitted(context, List.of(cancel), result))
                .doesNotThrowAnyException();

        assertThat(logs.entries).singleElement().satisfies(entry -> {
            assertThat(entry.getCompanyId()).isEqualTo(137L);
            assertThat(entry.getCode()).isEqualTo("GR-OLD");
            assertThat(entry.getState()).isEqualTo("ERROR");
            assertThat(entry.getMessageError()).contains("stage=" + stage, "CANCEL-GR-OLD", "GR-OLD",
                    failure.getMessage());
            assertThat(entry.getStackTrace()).contains(failure.getMessage());
        });
    }

    /**
     * Chạy logger thật; chỉ thay điểm persist bằng bộ nhớ để kiểm đủ nội dung log.
     */
    private static final class CapturedLogs extends LogSyncDataService {
        private final List<LogSyncData> entries = new ArrayList<>();

        private CapturedLogs() {
            super(new ObjectMapper(), null);
        }

        @Override
        protected LogSyncDataService getLogSyncDataService() {
            return this;
        }

        @Override
        public void saveLog(LogSyncData entry) {
            entries.add(entry);
        }
    }

    private InvHeaderDTO legacy() {
        return InvHeaderDTO.builder().id(1L).code("GR-OLD").transaction("GR").transType("GR-PO")
                .application("scm-po-service").build();
    }
}
