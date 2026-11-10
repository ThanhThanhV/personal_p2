package com.xdp.inv.service.summary;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WarehouseMonthlySummaryMergeTest {
    private final WarehouseMonthlySummaryRepo repo = mock(WarehouseMonthlySummaryRepo.class);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final WarehouseMonthlySummaryService service = new WarehouseMonthlySummaryService(
            repo, jdbc, mock(RedissonClient.class), mock(PlatformTransactionManager.class),
            mock(PartitionMaintenanceService.class), entityManager, mock(InventoryRevalueService.class),
            catalog, new ObjectMapper());
    private final LocalDate month = LocalDate.of(2026, 8, 1);

    @Test
    void rebuildKeepsValuationAndInvalidatesFutureCheckpoints() {
        when(repo.findClosedByCompanyIdAndMonthDate(100L, month.minusMonths(1))).thenReturn(Stream.empty());
        when(repo.findCurrentByCompanyIdAndMonthDate(100L, month)).thenReturn(Stream.empty());
        when(repo.findMovementItemIds(eq(100L), any(), any())).thenReturn(List.of(3L));
        when(catalog.itemsByIds(any(RequestContext.class), eq(Set.of(3L)))).thenReturn(Map.of(3L,
                ItemDTO.builder().id(3L).unit("KG").pricingMethod("MOVING_AVERAGE").build()));
        WarehouseMonthlyQtyProjection qty = mock(WarehouseMonthlyQtyProjection.class);
        when(qty.getCompanyId()).thenReturn(100L);
        when(qty.getSiteId()).thenReturn(1L);
        when(qty.getWarehouseId()).thenReturn(2L);
        when(qty.getItemId()).thenReturn(3L);
        when(qty.getUnit()).thenReturn("KG");
        when(qty.getImportQty()).thenReturn(new BigDecimal("10"));
        when(qty.getExportQty()).thenReturn(new BigDecimal("2"));
        when(qty.getFixedExportQty()).thenReturn(new BigDecimal("3"));
        WarehouseMonthlyAmountProjection amount = mock(WarehouseMonthlyAmountProjection.class);
        when(amount.getCompanyId()).thenReturn(100L);
        when(amount.getSiteId()).thenReturn(1L);
        when(amount.getWarehouseId()).thenReturn(2L);
        when(amount.getItemId()).thenReturn(3L);
        when(amount.getUnit()).thenReturn("KG");
        when(amount.getImportAmount()).thenReturn(new BigDecimal("100"));
        when(amount.getFixedExportAmount()).thenReturn(new BigDecimal("30"));
        when(repo.sumQtyByMonth(eq(100L), any(), any(), anyString())).thenReturn(Stream.of(qty));
        when(repo.sumAmountByMonth(eq(100L), any(), any(), anyString())).thenReturn(Stream.of(amount));
        doAnswer(invocation -> {
            List<WarehouseMonthlySummary> rows = invocation.getArgument(0);
            assertThat(rows).hasSize(1);
            WarehouseMonthlySummary row = rows.getFirst();
            assertThat(row.getExportQty()).isEqualByComparingTo("5");
            assertThat(row.getExportAmount()).isEqualByComparingTo("50");
            assertThat(row.getClosingQty()).isEqualByComparingTo("5");
            assertThat(row.getClosingAmount()).isEqualByComparingTo("50");
            assertThat(row.getAverageCost()).isEqualByComparingTo("10");
            return rows;
        }).when(repo).saveAll(anyList());

        service.rebuildMonth(RequestContext.of(100L, "tester"),
                WarehouseMonthlySummaryRequest.builder().year(2026).month(8).build());

        verify(repo).saveAll(anyList());
        verify(repo).invalidateClosedMonthsAfter(eq(100L), eq(month), any(), eq("tester"));
        verify(repo).flush();
        verify(entityManager).clear();
        verify(jdbc).update(argThat(sql -> sql.contains("UPDATE scm_inv_service.lot_transaction")), anyMap());
    }

    @Test
    void missingPreviousCheckpointStopsRebuildBeforeAnyWrite() {
        when(repo.findClosedByCompanyIdAndMonthDate(100L, month.minusMonths(1))).thenReturn(Stream.empty());
        when(repo.existsInventoryHistoryBefore(eq(100L), any())).thenReturn(true);

        assertThatThrownBy(() -> service.rebuildMonth(RequestContext.of(100L, "tester"),
                WarehouseMonthlySummaryRequest.builder().year(2026).month(8).build()))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Previous monthly summary is missing");

        verify(repo, never()).saveAll(anyList());
        verify(repo, never()).invalidateClosedMonthsAfter(anyLong(), any(), any(), anyString());
        verifyNoInteractions(jdbc, entityManager);
    }
}
