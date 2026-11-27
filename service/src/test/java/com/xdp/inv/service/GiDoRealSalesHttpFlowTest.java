package com.xdp.inv.service;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.projection.GiDoIssueLine;
import com.xdp.inv.handler.sync_calculation.gi.GICalculationHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.service.external.DoInventoryReferenceClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** SO là HTTP/service/DB PostgreSQL thật; snapshot tồn Kho giả lập, chạy validator và calculation production. */
@EnabledIfEnvironmentVariable(named = "DO_GI_REAL_SO_URL", matches = "http://127\\.0\\.0\\.1:[0-9]+")
class GiDoRealSalesHttpFlowTest {
    @Test
    void saveRecheckPostingStockConsumptionAndRemoteUsageCompensationAgreeAcrossHttp() {
        RequestContext context = RequestContext.of(137L, "tester");
        DoInventoryReferenceClient client = new DoInventoryReferenceClient(RestClient.create());
        ReflectionTestUtils.setField(client, "baseUrl", System.getenv("DO_GI_REAL_SO_URL"));
        ReflectionTestUtils.setField(client, "serviceKey", "simulation-key");
        InvTransactionRepo transactions = mock(InvTransactionRepo.class);
        ItemWarehouseAllocationRepo allocations = mock(ItemWarehouseAllocationRepo.class);
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        ItemWarehouseService stocks = mock(ItemWarehouseService.class);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        GiDoReferenceService service = new GiDoReferenceService(
                client, transactions, allocations, mdItemExchangeService, stocks, catalog, mock(RefUsageRepo.class),
                new StaticListableBeanFactory().getBeanProvider(WmsConfigService.class),
                new StaticListableBeanFactory().getBeanProvider(WmsTaskLineRepo.class));
        InvHeader header = InvHeader.builder().id(100L).code("GI-HTTP-001").transType("GI-SO").build();
        ItemDTO item = ItemDTO.builder().id(10L).companyId(137L).code("HH-001").name("Thép tấm").unit("PCS").build();
        ItemWarehouseDTO stock = ItemWarehouseDTO.builder().id(500L).itemId(10L).siteId(20L).warehouseId(30L)
                .unit("PCS").onHand(new BigDecimal("100")).available(new BigDecimal("100"))
                .allocated(BigDecimal.ZERO).allocatedSo(BigDecimal.ZERO).allocatedGi(BigDecimal.ZERO).build();
        ItemWarehouseAllocation own = ItemWarehouseAllocation.builder().id(800L).companyId(137L)
                .transactionId(1L).headerId(100L).itemId(10L).siteId(20L).warehouseId(30L)
                .itemWarehouseId(500L).type("GI").status(1).state("HOLD")
                .reservedQuantity(new BigDecimal("100")).remainingQuantity(new BigDecimal("100"))
                .executedQuantity(BigDecimal.ZERO).build();
        AtomicBoolean submitted = new AtomicBoolean();
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(new GiDoIssueLine(
                1L, 10L, 20L, 30L, null, 200L, "DO-001-1", "DO-001", "PCS", new BigDecimal("100"))));
        when(transactions.streamOtherGiDoUsage(eq(137L), eq(100L), anySet(), anySet()))
                .thenAnswer(call -> Stream.empty());
        when(transactions.streamOtherGiDoDrafts(eq(137L), eq(100L), anySet())).thenAnswer(call -> Stream.empty());
        when(allocations.findData(eq(137L), anySet(), anySet(), any(), anySet())).thenAnswer(call ->
                submitted.get() && "GI".equals(call.getArgument(3)) ? Stream.of(own) : Stream.empty());
        when(allocations.streamGiDoHoldDetails(eq(137L), anySet())).thenAnswer(call -> Stream.empty());
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(10L))).thenReturn(Map.of(10L, item));
        when(mdItemExchangeService.convertQuantity(eq(10L), any(), eq("PCS"), any(), eq(item))).thenAnswer(call -> {
            BigDecimal quantity = call.getArgument(3);
            return "BOX".equals(call.getArgument(1)) ? quantity.multiply(BigDecimal.TEN) : quantity;
        });
        when(stocks.getItemWarehouseDTOByIdsMap(eq(context), anySet(), anySet(), anySet()))
                .thenReturn(Map.of("stock", stock));
        when(stocks.buildItemWarehouseKey("PCS", 10L, 20L, 30L, null)).thenReturn("stock");
        when(catalog.warehousesByIds(context, Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).siteId(20L).siteCode("SITE-A").code("WH-A").name("Kho A").build()));
        when(catalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("SITE-A").isLocation(false).status(1).build()));

        // Lưu: Item/Site/kho so bằng mã, ID SO cố ý khác ID Kho. Lượng còn được SO chuẩn hóa từ 100 PCS → 10 BOX.
        GiDoReferenceService.DoIssuePlan draft = service.validateDoReference(context, header);
        assertThat(draft.usages()).singleElement().satisfies(usage -> {
            assertThat(usage.getQuantity()).isEqualByComparingTo("10");
            assertThat(usage.getUnit()).isEqualTo("BOX");
            assertThat(usage.getBaseQuantity()).isEqualByComparingTo("100");
        });
        submitted.set(true);
        stock.setAllocatedGi(new BigDecimal("100"));
        stock.setAllocated(new BigDecimal("100"));
        stock.setAvailable(BigDecimal.ZERO);
        GiDoReferenceService.DoIssuePlan posting = service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-HTTP-001").transType("GI-SO").build());

        // Ghi sổ bằng calculation thật: tiêu thụ claim GI, trừ tồn thực tế và không làm âm available.
        GICalculationHandler calculation = new GICalculationHandler();
        ItemWarehouseAllocationDTO claim = ItemWarehouseAllocationDTO.builder().id(800L)
                .itemWarehouseId(500L).reservedQuantity(new BigDecimal("100"))
                .remainingQuantity(new BigDecimal("100")).executedQuantity(BigDecimal.ZERO).state("HOLD").build();
        ReflectionTestUtils.invokeMethod(calculation, "processAllocation", stock,
                InvTransactionDTO.builder().id(1L).refId(200L).build(), new BigDecimal("100"),
                Map.of(1L, List.of(claim)), Map.of(), Map.of(), new HashMap<>(), new HashMap<>());
        ReflectionTestUtils.invokeMethod(calculation, "updateWarehouseStock", stock, new BigDecimal("100"));
        assertThat(stock.getOnHand()).isZero();
        assertThat(stock.getAllocatedGi()).isZero();
        assertThat(stock.getAvailable()).isZero();
        assertThat(claim.getRemainingQuantity()).isZero();

        recordAndComplete(service, context, posting, TransactionSynchronization.STATUS_COMMITTED);
        assertThat(client.getApprovedDoLinesForInventory(context, Set.of(200L))).isEmpty();
        // Retry ghi tuyệt đối rồi bù rollback xác định phải mở lại đúng lượng, release lặp vẫn no-op.
        recordAndComplete(service, context, posting, TransactionSynchronization.STATUS_ROLLED_BACK);
        client.releaseDoGiUsages(context, posting.usages());
        assertThat(client.getApprovedDoLinesForInventory(context, Set.of(200L))).hasSize(1);
    }

    private void recordAndComplete(GiDoReferenceService service, RequestContext context,
                                   GiDoReferenceService.DoIssuePlan plan, int result) {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.recordApprovedDoUsage(context, plan);
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(callback -> callback.afterCompletion(result));
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }
}
