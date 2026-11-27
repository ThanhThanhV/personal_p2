package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cursor phải được đóng cả khi xử lý thành công và khi validation ném lỗi.
 */
class InvHeaderWorkflowStreamTest {
    private final LotTransactionRepo lots = mock(LotTransactionRepo.class);
    private final InvTransactionRepo rows = mock(InvTransactionRepo.class);
    private final ItemWarehouseAllocationRepo allocations = mock(ItemWarehouseAllocationRepo.class);
    private final LotMasterRepo masters = mock(LotMasterRepo.class);
    private final MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
    private final MdInventoryCatalog items = mock(MdInventoryCatalog.class);
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final InvHeaderSubmissionValidator validator = new InvHeaderSubmissionValidator(
            lots, rows, allocations, null, null, provider(masters), provider(mdItemExchangeService),
            null, null, provider(items), null, null);

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void adjDongCursorTruocKiemItemVaKhiSoDongKhongKhop(boolean mismatch) {
        ArrayList<String> closed = new ArrayList<String>();
        when(rows.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(
                Stream.of(InvTransaction.builder().itemId(20L).build()).onClose(() -> closed.add("rows")));
        when(lots.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(
                (mismatch ? Stream.<LotTransaction>empty() : Stream.of(LotTransaction.builder().itemId(20L).build()))
                        .onClose(() -> closed.add("lots")));
        InvHeader header =
                InvHeader.builder().id(100L).transaction("ADJ-IN").transType("ADJ-IN").type("DIRECT").build();
        if (mismatch) {
            assertThatThrownBy(() -> validator.validateTransaction(context, header)).isInstanceOf(
                    BusinessException.class);
            verify(items, never()).validateActiveItems(any(), anySet());
        } else {
            validator.validateTransaction(context, header);
            verify(items).validateActiveItems(context, Set.of(20L));
        }
        assertThat(closed).containsExactly("rows", "lots");
    }

    @Test
    void transferGomMapTrucTiepVaDongTungCursorTruocQueryKeTiep() {
        ArrayList<String> events = new ArrayList<String>();
        when(lots.findByInvHeaderAndPickStatus(137L, 100L, 5)).thenReturn(List.of(
                LotTransaction.builder().lotId(10L).itemId(20L).refType("source").unit("EA").quantity(BigDecimal.ONE)
                        .build()));
        when(masters.findByCompanyIdAndIdInAndStatus(137L, Set.of(10L), 1)).thenReturn(
                Stream.of(LotMaster.builder().id(10L).available(BigDecimal.TEN).build())
                        .onClose(() -> events.add("master-closed")));
        when(lots.streamSumPendingQuantities(137L, Set.of(10L), 100L)).thenAnswer(call -> {
            assertThat(events).containsExactly("master-closed");
            return Stream.<Object[]>of(new Object[]{10L, BigDecimal.ONE}).onClose(() -> events.add("pending-closed"));
        });
        when(allocations.streamSumActiveRemainingByLot(anyLong(), anySet(), any(), anySet())).thenAnswer(call -> {
            assertThat(events).containsExactly("master-closed", "pending-closed");
            return Stream.<Object[]>of(new Object[]{10L, BigDecimal.ONE}).onClose(() -> events.add("hold-closed"));
        });
        ItemDTO item = ItemDTO.builder().id(20L).unit("EA").build();
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(20L))).thenReturn(Map.of(20L, item));
        when(mdItemExchangeService.convertQuantity(20L, "EA", "EA", BigDecimal.ONE, item)).thenReturn(BigDecimal.ONE);
        validator.validatePendingLotAvailableForTransfer(context, InvHeader.builder().id(100L).build());
        assertThat(events).containsExactly("master-closed", "pending-closed", "hold-closed");
        verify(lots, never()).sumPendingQuantities(anyLong(), anySet(), anyLong());
        verify(allocations, never()).sumActiveRemainingByLot(anyLong(), anySet(), any(), anySet());
    }

    @Test
    void loiTrongLucDocMapVanDongCursor() {
        ArrayList<String> closed = new ArrayList<String>();
        when(lots.findByInvHeaderAndPickStatus(137L, 100L, 5)).thenReturn(List.of(
                LotTransaction.builder().lotId(10L).refType("source").build()));
        when(masters.findByCompanyIdAndIdInAndStatus(137L, Set.of(10L), 1)).thenReturn(
                Stream.of(LotMaster.builder().id(10L).build()).onClose(() -> closed.add("master")));
        when(lots.streamSumPendingQuantities(137L, Set.of(10L), 100L)).thenReturn(
                Stream.<Object[]>of(new Object[]{"invalid-id", BigDecimal.ONE}).onClose(() -> closed.add("pending")));
        assertThatThrownBy(
                () -> validator.validatePendingLotAvailableForTransfer(context, InvHeader.builder().id(100L).build()))
                .isInstanceOf(ClassCastException.class);
        assertThat(closed).containsExactly("master", "pending");
        verify(allocations, never()).streamSumActiveRemainingByLot(anyLong(), anySet(), any(), anySet());
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(bean);
        return provider;
    }
}
