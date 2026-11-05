package com.xdp.inv.service;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GiDoReservationLifecycleTest {
    @Mock private InvTransactionRepo invTransactionRepo;
    @Mock private ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock private ItemWarehouseRepo itemWarehouseRepo;
    @Mock private LotTransactionRepo lotTransactionRepo;
    @Mock private MdInventoryCatalog mdCatalog;
    @Mock private ItemSiteService itemSiteService;
    @Mock private ItemWarehouseService itemWarehouseService;
    @Mock private LotService lotService;
    @Mock private ConfigService configService;
    @Mock private GiDoReferenceService giDoReferences;
    @InjectMocks private ItemWarehouseAllocationService service;
    private final RequestContext context = RequestContext.of(137L, "tester");

    @Test
    void submittingReservedIssueTransfersOwnershipWithoutIncreasingTotalAllocation() {
        InvHeader header = InvHeader.builder().id(100L).transaction("GI").transType("GI-SO").build();
        InvTransaction line = InvTransaction.builder().id(1L).itemId(10L).siteId(20L).warehouseId(30L)
                .unit("BOX").quantity(BigDecimal.ONE).build();
        ItemWarehouse stock = stock("100", "100", "0");
        ItemWarehouseAllocation parent = allocation(700L, "SO", "100");
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(Stream.of(line));
        when(mdCatalog.itemsByIds(context, Set.of(10L))).thenReturn(Map.of(
                10L, ItemDTO.builder().id(10L).code("HH-001").unit("PCS").build()));
        when(itemWarehouseService.getItemWarehouseByIdsMap(137L, Set.of(10L), Set.of(30L), Set.of(20L)))
                .thenReturn(Map.of("stock", stock));
        when(lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(137L, Set.of(1L)))
                .thenReturn(Stream.empty());
        when(giDoReferences.validateDoReference(context, header)).thenReturn(new GiDoReferenceService.DoIssuePlan(
                Map.of(1L, parent), Map.of(1L, BigDecimal.TEN)));
        when(giDoReferences.supportsDoReference(header)).thenReturn(true);
        when(itemWarehouseService.buildItemWarehouseKey("PCS", 10L, 20L, 30L, null)).thenReturn("stock");

        service.processGI(context, header);

        assertThat(stock.getAllocatedSo()).isEqualByComparingTo("90");
        assertThat(stock.getAllocatedGi()).isEqualByComparingTo("10");
        assertThat(stock.getAllocated()).isEqualByComparingTo("100");
        assertThat(stock.getAvailable()).isEqualByComparingTo("0");
        assertThat(parent.getRemainingQuantity()).isEqualByComparingTo("90");
        assertThat(parent.getExecutedQuantity()).isEqualByComparingTo("10");
        assertThat(parent.getState()).isEqualTo("CONFIRMED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SO", "DO"})
    void cancellingPendingIssueReturnsTheReservationToItsOriginalParent(String parentType) {
        ItemWarehouse stock = stock("100", "90", "10");
        ItemWarehouseAllocation child = allocation(800L, "GI", "10");
        child.setRefId(600L);
        ItemWarehouseAllocation parent = allocation(600L, parentType, "90");
        parent.setExecutedQuantity(BigDecimal.TEN);
        parent.setReservedQuantity(new BigDecimal("100"));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndHeaderIdAndState(137L, 100L, "HOLD"))
                .thenReturn(Stream.of(child));
        when(itemWarehouseService.getItemWarehouseByMap(context, Set.of(500L))).thenReturn(Map.of(500L, stock));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(137L, Set.of(600L)))
                .thenReturn(Stream.of(parent));

        service.cancelAllocation(context, 100L);

        assertThat(child.getState()).isEqualTo("CANCELLED");
        assertThat(parent.getRemainingQuantity()).isEqualByComparingTo("100");
        assertThat(parent.getExecutedQuantity()).isZero();
        assertThat(stock.getAllocatedSo()).isEqualByComparingTo("100");
        assertThat(stock.getAllocatedGi()).isZero();
        assertThat(stock.getAvailable()).isZero();
    }

    @Test
    void cancellingDoAlreadyClaimedByGiIsRejectedEvenWhenParentReleased() {
        ItemWarehouseAllocation parent = allocation(600L, "DO", "0");
        parent.setState("RELEASED");
        parent.setRefId(700L);
        parent.setExecutedQuantity(BigDecimal.TEN);
        when(itemWarehouseAllocationRepo.findData(eq(137L), anySet(), eq(Set.of(200L)), eq("DO"), anySet()))
                .thenReturn(Stream.of(parent));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(137L, Set.of(700L)))
                .thenReturn(Stream.of(allocation(700L, "SO", "0")));

        assertThatThrownBy(() -> service.processCancelDO(context, List.of(
                BaseTransactionDTO.builder().id(200L).build())))
                .isInstanceOf(BusinessException.class);
    }

    private ItemWarehouse stock(String onHand, String allocatedSo, String allocatedGi) {
        return ItemWarehouse.builder().id(500L).itemId(10L).siteId(20L).warehouseId(30L).unit("PCS")
                .onHand(new BigDecimal(onHand)).allocatedSo(new BigDecimal(allocatedSo))
                .allocatedGi(new BigDecimal(allocatedGi)).allocatedTransfer(BigDecimal.ZERO)
                .allocated(new BigDecimal(allocatedSo).add(new BigDecimal(allocatedGi)))
                .available(BigDecimal.ZERO).build();
    }

    private ItemWarehouseAllocation allocation(Long id, String type, String remaining) {
        return ItemWarehouseAllocation.builder().id(id).type(type).headerId(100L).transactionId(200L)
                .itemWarehouseId(500L).itemId(10L).siteId(20L).warehouseId(30L).state("HOLD").status(1)
                .reservedQuantity(new BigDecimal(remaining)).executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(new BigDecimal(remaining)).build();
    }
}
