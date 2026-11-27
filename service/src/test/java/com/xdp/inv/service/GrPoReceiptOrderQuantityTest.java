package com.xdp.inv.service;

import com.xdp.inv.dto.response.GrPoLineResponse.ProgressLine;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.support.MdUnitConverter;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GrPoReceiptOrderQuantityTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final InvTransactionCustomRepo repository = mock(InvTransactionCustomRepo.class);
    private final SharedGrTransactionAPI transactions = mock(SharedGrTransactionAPI.class);
    private final SharedRefUsagePoAPI usages = mock(SharedRefUsagePoAPI.class);
    private final GrPoRefService service = new GrPoRefService(mock(SharedGrHeaderAPI.class), transactions, usages,
            repository, mock(DataSource.class), mock(LogSyncDataService.class), mock(LogSyncDataRepo.class));
    private final ItemDTO item = ItemDTO.builder().id(20L).unit("KG").exchanges(List.of(
            ItemExchangeDTO.builder().fromUnit("TAN").toUnit("KG").rate(new BigDecimal("1000")).build())).build();

    @Test
    void first60Then40AndHistoricalFirstSnapshotDoesNotChangeOnRead() {
        GrTransactionDTO source = source(10L, "GR-1", "100", "KG");
        InvTransactionDTO first = line(1L, 10L, "GR-1", "60", "KG");
        capture(100L, List.of(first), Map.of(10L, source));
        assertThat(first.getReceiptOrderQuantity()).isEqualByComparingTo("100");
        assertThat(first.getQuantity()).isEqualByComparingTo("60");

        when(repository.grPoApprovedQuantities(eq(context), eq(200L), any()))
                .thenReturn(List.of(new ProgressLine(10L, "KG", 1, new BigDecimal("60"))));
        InvTransactionDTO second = line(2L, 10L, "GR-1", "40", "KG");
        capture(200L, List.of(second), Map.of(10L, source));
        assertThat(second.getReceiptOrderQuantity()).isEqualByComparingTo("40");
        assertThat(first.getReceiptOrderQuantity()).isEqualByComparingTo("100");
        verify(repository).grPoApprovedQuantities(context, 100L, Map.of(10L, "GR-1"));
        verify(repository).grPoApprovedQuantities(context, 200L, Map.of(10L, "GR-1"));
        verifyNoInteractions(usages, transactions);
    }

    @Test
    void unitsConvertThroughBaseWithoutRequiringReverseExchangeAndOverrideClientSnapshot() {
        when(repository.grPoApprovedQuantities(eq(context), eq(100L), any()))
                .thenReturn(List.of(new ProgressLine(10L, "KG", 1, new BigDecimal("600"))));
        InvTransactionDTO line = line(1L, 10L, "GR-1", "0.4", "TAN");
        line.setReceiptOrderQuantity(new BigDecimal("999"));
        capture(100L, List.of(line), Map.of(10L, source(10L, "GR-1", "1000", "KG")));
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("0.4");
        assertThat(line.getQuantity()).isEqualByComparingTo("0.4");
    }

    @Test
    void modalQuantityUsesGrUnitWhileAvailableMayAlsoSubtractPendingAndDrafts() {
        when(repository.grPoApprovedQuantities(eq(context), eq(100L), any()))
                .thenReturn(List.of(new ProgressLine(10L, "KG", 1, new BigDecimal("600"))));
        Map<Long, BigDecimal> quantities = service.receiptOrderQuantities(context, 100L,
                Map.of(10L, source(10L, "GR-1", "1", "TAN")), Map.of(20L, item));
        assertThat(quantities.get(10L)).isEqualByComparingTo("0.4");
        verifyNoInteractions(usages);
    }

    @Test
    void multipleGrSourcesAndSameItemAreIndependentAndBatchQueryRunsOnce() {
        when(repository.grPoApprovedQuantities(eq(context), eq(100L), any()))
                .thenReturn(List.of(new ProgressLine(10L, "KG", 1, new BigDecimal("60")),
                        new ProgressLine(11L, "KG", 1, new BigDecimal("50"))));
        InvTransactionDTO first = line(1L, 10L, "GR-1", "40", "KG");
        InvTransactionDTO second = line(2L, 11L, "GR-2", "70", "KG");
        capture(100L, List.of(first, second), Map.of(10L, source(10L, "GR-1", "100", "KG"),
                11L, source(11L, "GR-2", "200", "KG")));
        assertThat(first.getReceiptOrderQuantity()).isEqualByComparingTo("40");
        assertThat(second.getReceiptOrderQuantity()).isEqualByComparingTo("150");
        verify(repository, times(1)).grPoApprovedQuantities(context, 100L, Map.of(10L, "GR-1", 11L, "GR-2"));
    }

    @Test
    void splitLinesAreSummedBeforeExceedCheck() {
        InvTransactionDTO first = line(1L, 10L, "GR-1", "60", "KG");
        InvTransactionDTO second = line(2L, 10L, "GR-1", "41", "KG");
        assertThatThrownBy(() -> capture(100L, List.of(first, second),
                Map.of(10L, source(10L, "GR-1", "100", "KG"))))
                .isInstanceOf(BusinessException.class);
        assertThat(first.getReceiptOrderQuantity()).isNull();
    }

    @Test
    void approvalRecalculatesDraftAfterAnotherReceiptPosts() {
        InvTransactionDTO line = line(1L, 10L, "GR-1", "40", "KG");
        Map<Long, GrTransactionDTO> sources = Map.of(10L, source(10L, "GR-1", "100", "KG"));
        capture(100L, List.of(line), sources);
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("100");
        when(repository.grPoApprovedQuantities(eq(context), eq(100L), any()))
                .thenReturn(List.of(new ProgressLine(10L, "KG", 1, new BigDecimal("60"))));
        capture(100L, List.of(line), sources);
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("40");
    }

    @Test
    void canceledReceiptReleasedByQueryAllowsNextReceiptToUseFullQuantity() {
        // Repository chỉ trả approved chưa hủy. Không có movement hợp lệ tức lượng nhập lại là GR gốc.
        InvTransactionDTO line = line(1L, 10L, "GR-1", "100", "KG");
        capture(100L, List.of(line), Map.of(10L, source(10L, "GR-1", "100", "KG")));
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("100");
    }

    @Test
    void missingExchangeOrWrongSourceFailsInsteadOfShowingZero() {
        InvTransactionDTO line = line(1L, 10L, "GR-1", "1", "BOX");
        assertThatThrownBy(() -> capture(100L, List.of(line),
                Map.of(10L, source(10L, "GR-1", "100", "KG")))).isInstanceOf(BusinessException.class);
        line.setUnit("KG");
        assertThatThrownBy(() -> capture(100L, List.of(line),
                Map.of(10L, source(10L, "GR-OTHER", "100", "KG")))).isInstanceOf(BusinessException.class);
    }

    @Test
    void unrelatedReceiptAndCancellationDoNotQueryOrCapture() {
        InvTransactionDTO line = line(1L, 10L, "GR-1", "1", "KG");
        InvHeader header = InvHeader.builder().id(100L).transType("GR").build();
        service.captureReceiptOrderQuantities(context, header, List.of(line), Map.of(20L, item));
        header.setTransType("GR-PO");
        header.setRefType(ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue());
        service.captureReceiptOrderQuantities(context, header, List.of(line), Map.of(20L, item));
        assertThat(line.getReceiptOrderQuantity()).isNull();
        verifyNoInteractions(repository, transactions);
    }

    @Test
    void replacingReferenceIgnoresOldSourceAndItsUnloadedItem() {
        GrTransactionDTO previous = source(11L, "GR-OLD", "200", "BOX");
        previous.setItemId(99L);
        InvTransactionDTO line = line(1L, 10L, "GR-1", "60", "KG");
        capture(100L, List.of(line), Map.of(10L, source(10L, "GR-1", "100", "KG"), 11L, previous));
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("100");
        verify(repository).grPoApprovedQuantities(context, 100L, Map.of(10L, "GR-1"));
    }

    @Test
    void legacySourceWithoutHeaderCodeUsesValidatedReceiptReference() {
        GrTransactionDTO source = source(10L, null, "100", "KG");
        InvTransactionDTO line = line(1L, 10L, "GR-1", "60", "KG");
        capture(100L, List.of(line), Map.of(10L, source));
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("100");
        verify(repository).grPoApprovedQuantities(context, 100L, Map.of(10L, "GR-1"));
    }

    @Test
    void approvalUsesExistingWriteLockAndLoadsAllSourcesOnce() {
        GrPoRefService approval = spy(service);
        doNothing().when(approval).lock(context);
        InvHeader header = InvHeader.builder().id(100L).transType("GR-PO").build();
        InvTransactionDTO line = line(1L, 10L, "GR-1", "60", "KG");
        when(transactions.inventoryLines(context, Set.of("GR-1")))
                .thenReturn(List.of(source(10L, "GR-1", "100", "KG")));
        approval.captureReceiptOrderQuantities(context, header, List.of(line), Map.of(20L, item));
        verify(approval).lock(context);
        verify(transactions, times(1)).inventoryLines(context, Set.of("GR-1"));
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("100");
    }

    @Test
    void repeatedItemAndUnitOnlyResolveExchangeOncePerBatch() {
        List<InvTransactionDTO> lines = new ArrayList<>();
        for (long id = 1; id <= 100; id++) {
            lines.add(line(id, 10L, "GR-1", "0.01", "TAN"));
        }
        try (MockedStatic<MdUnitConverter> conversions = mockStatic(MdUnitConverter.class, CALLS_REAL_METHODS)) {
            capture(100L, lines, Map.of(10L, source(10L, "GR-1", "1000", "KG")));
            assertThat(lines).allSatisfy(line ->
                    assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("1"));
            conversions.verify(() -> MdUnitConverter.convertAll(item, "TAN", BigDecimal.ONE), times(1));
        }
        verify(repository, times(1)).grPoApprovedQuantities(context, 100L, Map.of(10L, "GR-1"));
    }

    @Test
    void receiptSnapshotKeepsEightDecimalsAfterUnitConversion() {
        InvTransactionDTO line = line(1L, 10L, "GR-1", "0.1", "TAN");
        capture(100L, List.of(line), Map.of(10L, source(10L, "GR-1", "123.456789", "KG")));
        assertThat(line.getReceiptOrderQuantity()).isEqualByComparingTo("0.12345679");
        assertThat(line.getReceiptOrderQuantity().scale()).isEqualTo(8);
        assertThat(line.getQuantity()).isEqualByComparingTo("0.1");
    }

    @Test
    void batchSnapshotIncludesExplicitEmptySourcesAndRejectsUnboundedOrWildcardRequests() {
        when(repository.grPoApprovedProgress(context, Set.of("GR-1", "GR-2")))
                .thenReturn(new HashMap<>(Map.of("GR-1", List.of(receiptProgress()))));
        Map<String, List<ProgressLine>> result = service.approvedProgressSnapshot(context, Set.of("GR-1", "GR-2"));
        assertThat(result.get("GR-1")).hasSize(1);
        assertThat(result.get("GR-2")).isEmpty();
        assertThatThrownBy(() -> service.approvedProgressSnapshot(context, Set.of("#"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.approvedProgressSnapshot(context, Set.of())).isInstanceOf(BusinessException.class);
        Set<String> large = new HashSet<>();
        for (int index = 0; index < 201; index++) {
            large.add("GR-" + index);
        }
        assertThatThrownBy(() -> service.approvedProgressSnapshot(context, large)).isInstanceOf(BusinessException.class);
    }

    private ProgressLine receiptProgress() {
        return new ProgressLine(10L, "KG", 1, new BigDecimal("50"));
    }

    private void capture(Long headerId, List<InvTransactionDTO> lines, Map<Long, GrTransactionDTO> sources) {
        service.captureReceiptOrderQuantities(context, InvHeader.builder().id(headerId).transType("GR-PO").build(),
                lines, sources, Map.of(20L, item));
    }

    private GrTransactionDTO source(Long id, String code, String quantity, String unit) {
        return GrTransactionDTO.builder().id(id).headerCode(code).itemId(20L)
                .quantity(new BigDecimal(quantity)).unit(unit).build();
    }

    private InvTransactionDTO line(Long id, Long sourceId, String code, String quantity, String unit) {
        return InvTransactionDTO.builder().id(id).refId(sourceId).refHeaderCode(code).itemId(20L)
                .quantity(new BigDecimal(quantity)).unit(unit).build();
    }
}
