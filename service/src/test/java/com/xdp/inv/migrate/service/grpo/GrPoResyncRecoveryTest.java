package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.service.inventory.InventoryResyncReplayService;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GrPoResyncRecoveryTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final GrPoMigrationReferenceSupport references = mock(GrPoMigrationReferenceSupport.class);
    private final InventoryResyncReplayService replay = mock(InventoryResyncReplayService.class);
    private final ItemSharedService items = mock(ItemSharedService.class);
    private final MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
            mock(SiteSharedService.class), mock(WarehouseSharedService.class),
            mock(WarehouseLocationSharedService.class));
    private final GrPoMigrationService service = new GrPoMigrationService(jdbc, mock(ExecuteErpMdService.class),
            mock(PoReceivingBalanceService.class), mock(RedisLockService.class), mock(AccountUsageValidator.class),
            mock(LogSyncDataService.class), references, replay, mock(InventoryResyncLockService.class), null, catalog);

    @BeforeEach
    void metadata() {
        when(items.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                ItemDTO.builder().id(20L).code("TPS-TEST").name("Vật tư kiểm thử").unit("EA")
                        .pricingMethod("MOVING_AVERAGE").build()));
    }

    @Test
    void unchangedQuantityAndCostStillRunTheFullRecoveryPreview() {
        compare(line());
        when(replay.replay(eq(context), eq(List.of(20L)), eq(true), any()))
                .thenReturn(Map.of("readyToMerge", true, "restoredPairs", 3));

        Map<String, Object> result = service.resync(context, GrPoResyncRequest.builder().codes(List.of("GR-1")).build());

        assertThat(result).containsEntry("changedTransactions", 0).containsEntry("checkOnly", true);
        assertThat(result.get("inventoryReplay")).isEqualTo(Map.of("readyToMerge", true, "restoredPairs", 3));
        verify(replay).replay(eq(context), eq(List.of(20L)), eq(true), any());
        verify(references, never()).refreshUsage(any(), any());
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void poDocumentDateChangesAreIncludedEvenWhenTheAmountsMatch() {
        Map<String, Object> line = line();
        line.put("inventory_trans_date", Date.from(Instant.parse("2026-10-02T01:00:00Z")));
        compare(line);
        when(replay.replay(eq(context), anyList(), eq(true), any())).thenReturn(Map.of("readyToMerge", true));

        Map<String, Object> result = service.resync(context, GrPoResyncRequest.builder().build());

        assertThat((List<?>) result.get("dateDifferences")).singleElement().satisfies(difference ->
                assertThat(difference.toString()).contains("GR-1", "transDateBefore", "transDateAfter"));
        assertThat(result).containsEntry("changedTransactions", 0);
        verify(replay).replay(eq(context), eq(List.of(20L)), eq(true), any());
    }

    @Test
    void changedItemScopeIsRejectedBeforeAnyRecoveryWrite() {
        Map<String, Object> line = line();
        line.put("inv_item_id", 21L);
        compare(line);

        assertThatThrownBy(() -> service.resync(context, GrPoResyncRequest.builder().build()))
                .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                        assertThat(failure.getReport().toString()).contains("GR-1", "TPS-TEST"));
        verifyNoInteractions(replay);
    }

    @Test
    void anUnknownRequestedReceiptCannotBeReportedAsSuccessfulRecovery() {
        when(references.compare(eq(context), anyList())).thenReturn(
                new GrPoMigrationReferenceSupport.Comparison(List.of(), List.of(), List.of()));
        assertThatThrownBy(() -> service.resync(context,
                GrPoResyncRequest.builder().codes(List.of("GR-MISSING")).build()))
                .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                        assertThat(failure.getReport().toString()).contains("GR-MISSING"));
        verifyNoInteractions(replay);
    }

    private void compare(Map<String, Object> line) {
        when(references.compare(eq(context), anyList())).thenReturn(
                new GrPoMigrationReferenceSupport.Comparison(List.of(line), List.of(), List.of()));
    }

    private Map<String, Object> line() {
        Map<String, Object> row = new HashMap<>();
        Map<String, Object> fields = Map.of("item_id", 20L, "site_id", 30L, "warehouse_id", 40L,
                "quantity", BigDecimal.TEN, "unit", "EA", "unit_cost", new BigDecimal("20"),
                "total_amount", new BigDecimal("200"));
        fields.forEach((key, value) -> {
            row.put("source_" + key, value);
            row.put("inv_" + key, value);
        });
        row.put("gr_code", "GR-1");
        row.put("gr_transaction_id", 11L);
        row.put("inv_transaction_id", 101L);
        row.put("inv_header_id", 1L);
        row.put("inventory_header_id", 1L);
        row.put("source_header_total", new BigDecimal("200"));
        row.put("inventory_header_total", new BigDecimal("200"));
        row.put("source_receipt_date", Date.from(Instant.parse("2026-10-01T01:00:00Z")));
        row.put("inventory_trans_date", row.get("source_receipt_date"));
        row.put("lot_id", 500L);
        row.put("lot_transaction_needs_repair", false);
        row.put("inv_version", 0L);
        row.put("inventory_header_version", 0L);
        return row;
    }
}
