package com.xdp.inv.service.summary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.record.WarehouseMonthlySummaryRecord;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class WarehouseMonthlySummaryMdTest {

    private final RequestContext context = RequestContext.of(137L, "tester");
    private final WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ItemSharedService itemSharedService = mock(ItemSharedService.class);
    private final SiteSharedService siteSharedService = mock(SiteSharedService.class);
    private final WarehouseSharedService warehouseSharedService = mock(WarehouseSharedService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class),
            itemSharedService, siteSharedService, warehouseSharedService, mock(WarehouseLocationSharedService.class));
    private final WarehouseMonthlySummaryService service = new WarehouseMonthlySummaryService(
            repository, jdbc, mock(RedissonClient.class), mock(PlatformTransactionManager.class),
            mock(PartitionMaintenanceService.class), mock(EntityManager.class), mock(InventoryRevalueService.class),
            catalog, mapper);

    @Test
    void openingAndPeriodQuantityAndMoneyShareOneMdBatchAndKeepLedgerAmounts() throws Exception {
        ItemDTO item = ItemDTO.builder().id(10L).code("MD-A").unit("EA").pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("123.123456789012")).build();
        when(repository.findClosedByCompanyIdAndMonthDate(eq(137L), any())).thenAnswer(call -> Stream.empty());
        when(repository.findMovementItemIds(eq(137L), any(), any())).thenReturn(List.of(10L));
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L, item));
        AtomicReference<String> payload = new AtomicReference<>();
        AtomicInteger quantityCalls = new AtomicInteger();
        AtomicInteger amountCalls = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        when(repository.sumQtyByMonth(eq(137L), any(), any(), anyString())).thenAnswer(call -> {
            String json = call.getArgument(3);
            if (payload.get() == null) payload.set(json);
            assertThat(json).isEqualTo(payload.get());
            boolean opening = quantityCalls.getAndIncrement() == 0;
            return Stream.of(quantity(opening ? "10" : "0", opening ? "0" : "2", opening ? "0" : "1"))
                    .onClose(closed::incrementAndGet);
        });
        when(repository.sumAmountByMonth(eq(137L), any(), any(), anyString())).thenAnswer(call -> {
            assertThat((String) call.getArgument(3)).isEqualTo(payload.get());
            boolean opening = amountCalls.getAndIncrement() == 0;
            return Stream.of(amount(opening ? "100" : "0", opening ? "0" : "20", opening ? "0" : "15"))
                    .onClose(closed::incrementAndGet);
        });

        List<WarehouseMonthlySummaryRecord> result = service.calculateBalance(context,
                WarehouseMonthlySummaryRequest.builder().fromDate(LocalDate.of(2026, 8, 5))
                        .toDate(LocalDate.of(2026, 8, 6)).build());

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().openingQty()).isEqualByComparingTo("10");
        assertThat(result.getFirst().openingAmount()).isEqualByComparingTo("100");
        assertThat(result.getFirst().closingQty()).isEqualByComparingTo("7");
        assertThat(result.getFirst().closingAmount()).isEqualByComparingTo("65");
        assertThat(closed.get()).isEqualTo(4);
        JsonNode configuration = mapper.readTree(payload.get()).get(0);
        assertThat(configuration.path("pricing_method").asText()).isEqualTo("STANDARD_COST");
        assertThat(configuration.path("standard_cost").decimalValue()).isEqualByComparingTo("123.123456789012");
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(itemSharedService);
    }

    @Test
    void missingMdConfigurationFailsBeforeAnyMovementCanBeDroppedOrWritten() {
        when(repository.findClosedByCompanyIdAndMonthDate(eq(137L), any())).thenAnswer(call -> Stream.empty());
        when(repository.findMovementItemIds(eq(137L), any(), any())).thenReturn(List.of(10L));
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of());

        assertThatThrownBy(() -> service.calculateBalance(context,
                WarehouseMonthlySummaryRequest.builder().fromDate(LocalDate.of(2026, 8, 1))
                        .toDate(LocalDate.of(2026, 8, 31)).build())).isInstanceOf(BusinessException.class);

        verify(repository, never()).sumQtyByMonth(anyLong(), any(), any(), anyString());
        verify(repository, never()).sumAmountByMonth(anyLong(), any(), any(), anyString());
        verify(repository, never()).saveAll(any());
    }

    @Test
    void repriceUpdatesKeepTenantAndProtectedItemFiltersAndUseMdPricingIds() {
        Map<Long, ItemDTO> items = Map.of(
                10L, ItemDTO.builder().id(10L).pricingMethod("STANDARD_COST").build(),
                11L, ItemDTO.builder().id(11L).pricingMethod("MOVING_AVERAGE").build());
        AtomicInteger updates = new AtomicInteger();
        when(jdbc.update(anyString(), anyMap())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            Map<String, Object> parameters = call.getArgument(1);
            assertThat(sql).doesNotContain("scm_inv_service.item ", "item.pricing_method")
                    .contains("company_id = :companyId", "modified_date = NOW()", "version = COALESCE(");
            assertThat(parameters).containsEntry("companyId", 137L).containsEntry("requester", "tester")
                    .containsEntry("movingAverageItems", "{11}").containsEntry("revaluedItems", "{11}");
            if (!sql.contains("UPDATE scm_inv_service.inv_header ih")) {
                assertThat(sql).contains("ANY(CAST(:movingAverageItems AS bigint[]))",
                        "ANY(CAST(:revaluedItems AS bigint[]))", "<> 'GI-RET'");
            }
            updates.incrementAndGet();
            return 1;
        });

        ReflectionTestUtils.invokeMethod(service, "repriceAverageGi", context, LocalDate.of(2026, 8, 1),
                Instant.parse("2026-07-31T17:00:00Z"), Instant.parse("2026-08-31T17:00:00Z"), Set.of(11L), items);

        assertThat(updates.get()).isEqualTo(5);
    }

    @Test
    void shortageUsesMdLabelsAndOwnDecreaseHistoryAfterTheCalculationStops() {
        when(repository.findClosedByCompanyIdAndMonthDate(137L, LocalDate.of(2026, 7, 1)))
                .thenReturn(Stream.of(WarehouseMonthlySummary.builder().companyId(137L).siteId(1L).warehouseId(2L)
                        .itemId(10L).locationType("warehouse").closingQty(new BigDecimal("5"))
                        .closingAmount(new BigDecimal("50")).unit("EA").build()));
        when(repository.findCurrentByCompanyIdAndMonthDate(137L, LocalDate.of(2026, 8, 1))).thenReturn(Stream.empty());
        when(repository.findMovementItemIds(eq(137L), any(), any())).thenReturn(List.of(10L));
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-ITEM").name("Hàng MD").pricingMethod("MOVING_AVERAGE").build()));
        WarehouseMonthlyQtyProjection shortage = quantity("0", "8", "0");
        when(repository.sumQtyByMonth(eq(137L), any(), any(), anyString())).thenReturn(Stream.of(shortage));
        when(repository.sumAmountByMonth(eq(137L), any(), any(), anyString())).thenReturn(Stream.empty());
        when(siteSharedService.findMapByIds(137L, "tester", Set.of(1L))).thenReturn(Map.of(1L,
                SiteDTO.builder().id(1L).code("MD-SITE").name("Nhà máy MD").build()));
        when(warehouseSharedService.findMapByIds(137L, "tester", Set.of(2L))).thenReturn(Map.of(2L,
                WarehouseDTO.builder().id(2L).code("MD-WH").name("Kho MD").build()));
        when(jdbc.query(anyString(), anyMap(), any(ResultSetExtractor.class))).thenReturn("GI-01");

        assertThatThrownBy(() -> service.rebuildMonth(context,
                WarehouseMonthlySummaryRequest.builder().year(2026).month(8).build()))
                .isInstanceOf(BusinessException.class).hasMessageContaining("MD-SITE (Nhà máy MD)")
                .hasMessageContaining("MD-WH (Kho MD)").hasMessageContaining("MD-ITEM (Hàng MD)")
                .hasMessageContaining("shortageQty=3").hasMessageContaining("GI-01");

        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(itemSharedService);
        verify(repository, never()).saveAll(any());
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    private WarehouseMonthlyQtyProjection quantity(String imports, String exports, String fixedExports) {
        WarehouseMonthlyQtyProjection row = mock(WarehouseMonthlyQtyProjection.class);
        when(row.getCompanyId()).thenReturn(137L);
        when(row.getSiteId()).thenReturn(1L);
        when(row.getWarehouseId()).thenReturn(2L);
        when(row.getLocationId()).thenReturn(null);
        when(row.getItemId()).thenReturn(10L);
        when(row.getLocationType()).thenReturn("warehouse");
        when(row.getUnit()).thenReturn("EA");
        when(row.getImportQty()).thenReturn(new BigDecimal(imports));
        when(row.getExportQty()).thenReturn(new BigDecimal(exports));
        when(row.getFixedExportQty()).thenReturn(new BigDecimal(fixedExports));
        return row;
    }

    private WarehouseMonthlyAmountProjection amount(String imports, String exports, String fixedExports) {
        WarehouseMonthlyAmountProjection row = mock(WarehouseMonthlyAmountProjection.class);
        when(row.getCompanyId()).thenReturn(137L);
        when(row.getSiteId()).thenReturn(1L);
        when(row.getWarehouseId()).thenReturn(2L);
        when(row.getLocationId()).thenReturn(null);
        when(row.getItemId()).thenReturn(10L);
        when(row.getLocationType()).thenReturn("warehouse");
        when(row.getUnit()).thenReturn("EA");
        when(row.getImportAmount()).thenReturn(new BigDecimal(imports));
        when(row.getExportAmount()).thenReturn(new BigDecimal(exports));
        when(row.getFixedExportAmount()).thenReturn(new BigDecimal(fixedExports));
        return row;
    }
}
