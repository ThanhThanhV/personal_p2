package com.xdp.inv.migrate.service.revalue;

import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryRevalueServiceTest {

    private final InventoryRevalueRepository repository = mock(InventoryRevalueRepository.class);
    private final RevalueSourcePolicy sources = mock(RevalueSourcePolicy.class);
    private final RevaluePeriodGuard periods = mock(RevaluePeriodGuard.class);
    private final InventoryRevalueService service = new InventoryRevalueService(repository,
            mock(InventoryResyncLockService.class), mock(RedisLockService.class), periods, sources);
    private final RequestContext context = RequestContext.of(137L, "tester");

    @BeforeEach
    void setup() {
        when(repository.auditReady()).thenReturn(true);
        when(repository.roots(anyLong(), anyList())).thenReturn(RevalueFixture.company().all("inv_transaction"));
        when(repository.snapshot(anyLong(), any())).thenAnswer(invocation -> RevalueFixture.company());
        when(repository.sourceProof(anyLong(), any())).thenAnswer(invocation -> RevalueFixture.company());
        when(sources.describe(any(), any(), any())).thenReturn(RevalueRows.JSON.createObjectNode());
    }

    @Test
    void defaultCheckNeverWritesOrPublishesAndApplyRechecksSamePlan() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        request.setCheck(null);
        InventoryRevalueResult preview = service.revalue(context, request);
        assertThat(preview.status()).isEqualTo("CHECKED");
        verify(repository, never()).publicationFence();
        verify(repository, never()).write(any(), anyList());

        request.setCheck(false);
        request.setRequestId("RUN-1");
        request.setExpectedPlanDigest(preview.planDigest());
        InventoryRevalueResult result = service.revalue(context, request);
        assertThat(result.status()).isEqualTo("APPLIED");
        verify(repository).publicationFence();
        verify(repository).write(any(), anyList());
        verify(repository).audit(any(), anyLong(), anyString(), anyString(), anyString(), any(), any(), anyList());
        verify(sources, times(2)).describe(any(), any(), any());
    }

    @Test
    void closedPeriodPreventsAnyWriterOrAudit() {
        doThrow(RevalueRows.error("PERIOD_CLOSED", "inv_header", null, "Kỳ đóng ở 06/2026"))
                .when(periods).validate(any(), anyList());
        assertThatThrownBy(() -> service.revalue(context, RevalueFixture.request("GR-1", 101, "120")))
                .hasMessageContaining("Kỳ đóng");
        verify(repository, never()).write(any(), anyList());
        verify(repository, never()).publicationFence();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "invalid"})
    void missingMigrationKeyRejectedBeforeDatabase(String key) {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        request.setKey(key);
        assertThatThrownBy(() -> service.revalue(context, request)).hasMessageContaining("migration key");
        verify(repository, never()).lockCompany(anyLong());
    }

    @Test
    void duplicateLineAcrossDocumentsIsRejectedBeforeDatabase() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        request.setDocuments(List.of(request.getDocuments().getFirst(), request.getDocuments().getFirst()));
        assertThatThrownBy(() -> service.revalue(context, request)).hasMessageContaining("trùng");
        verify(repository, never()).lockCompany(anyLong());
    }

    @Test
    void applyWithoutCheckDigestOrRequestIdIsRejected() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        request.setCheck(false);
        assertThatThrownBy(() -> service.revalue(context, request)).hasMessageContaining("expectedPlanDigest");
        verify(repository, never()).lockCompany(anyLong());
    }

    @Test
    void sourceOrConfigChangeAfterCheckBlocksApply() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = service.revalue(context, request);
        when(repository.snapshot(anyLong(), any())).thenAnswer(invocation -> {
            RevalueRows changed = RevalueFixture.company();
            changed.get("item", 20).put("name", "Changed after preview");
            return changed;
        });
        request.setCheck(false);
        request.setRequestId("STALE");
        request.setExpectedPlanDigest(preview.planDigest());
        assertThatThrownBy(() -> service.revalue(context, request)).hasMessageContaining("Nguồn đã thay đổi");
        verify(repository, never()).write(any(), anyList());
    }

    @Test
    void reusedRequestIdWithDifferentContentFailsBeforeReplay() {
        when(repository.applied(anyLong(), anyString())).thenReturn(RevalueRows.JSON.createObjectNode().put("payload_digest", "other"));
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        request.setCheck(false);
        request.setRequestId("REUSED");
        request.setExpectedPlanDigest("a".repeat(64));
        assertThatThrownBy(() -> service.revalue(context, request)).hasMessageContaining("nội dung khác");
        verify(repository, never()).snapshot(anyLong(), any());
    }
}
