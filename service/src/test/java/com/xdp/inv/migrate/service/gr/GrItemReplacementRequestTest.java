package com.xdp.inv.migrate.service.gr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.gr.GrReplaceItemsRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationReferenceSupport;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.migrate.service.inventory.InventoryResyncReplayService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class GrItemReplacementRequestTest {

    @Test
    void sourceRowsReceiveMdLabelsAndSerialPolicyInOneBatchWithoutChangingStoredPricingOrExpiry() {
        ItemSharedService items = mock(ItemSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
                mock(SiteSharedService.class), mock(WarehouseSharedService.class),
                mock(WarehouseLocationSharedService.class));
        GrItemReplacementService replacement = new GrItemReplacementService(jdbc, new ObjectMapper(),
                mock(RedisLockService.class), mock(InventoryResyncLockService.class), replay,
                mock(GrItemReplacementGuard.class), po, mock(AccountUsageValidator.class),
                mock(HistoricalStockValidator.class), catalog);
        Map<String, Object> raw = Map.of("id", 1L, "item_id", 10L, "pricing_method", "FIFO",
                "unit_cost", new BigDecimal("123456789012.123456789012"), "data", "{\"expiryPolicy\":\"snapshot\"}");
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(raw, raw));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-10").name("From MD").serialRequired(true)
                        .pricingMethod("STANDARD_COST").build()));

        List<Map<String, Object>> result = ReflectionTestUtils.invokeMethod(replacement,
                "source", RequestContext.of(137L, "tester"), Map.of("companyId", 137L,
                        "headerId", 100L, "transactionIds", List.of(1L)));

        assertThat(result).hasSize(2);
        assertThat(result.getFirst()).containsEntry("item_code", "MD-10").containsEntry("item_name", "From MD")
                .containsEntry("serial_required", true).containsEntry("pricing_method", "FIFO")
                .containsEntry("unit_cost", raw.get("unit_cost")).containsEntry("data", raw.get("data"));
        assertThat(raw).doesNotContainKey("item_code");
        verify(items).findMapByIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(items);
        verify(jdbc).queryForList(argThat(sql -> !sql.contains("scm_inv_service.item ")), anyMap());
    }
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final GrPoMigrationReferenceSupport po = mock(GrPoMigrationReferenceSupport.class);
    private final InventoryResyncReplayService replay = mock(InventoryResyncReplayService.class);
    private final GrItemReplacementService service = new GrItemReplacementService(jdbc, new ObjectMapper(),
            mock(RedisLockService.class), mock(InventoryResyncLockService.class), replay,
            mock(GrItemReplacementGuard.class), po, mock(AccountUsageValidator.class), mock(HistoricalStockValidator.class),
            mock(MdInventoryCatalog.class));

    @ParameterizedTest
    @ValueSource(strings = {"key", "code", "reason", "items", "duplicate", "old", "new", "id", "large", "null"})
    void invalidInputIsRejectedBeforeLocksSqlOrRemoteCalls(String field) {
        GrReplaceItemsRequest.Row line = new GrReplaceItemsRequest.Row(1L, "OLD", "NEW", null, null, null);
        GrReplaceItemsRequest request = GrReplaceItemsRequest.builder()
                .key(MigrationKeyPolicy.allowedKeys().iterator().next()).code("GR").reason("Sửa hàng")
                .items(List.of(line)).build();
        switch (field) {
            case "key" -> request.setKey(null);
            case "code" -> request.setCode(" ");
            case "reason" -> request.setReason(" ");
            case "items" -> request.setItems(List.of());
            case "duplicate" -> request.setItems(List.of(line, line));
            case "old" -> request.setItems(List.of(new GrReplaceItemsRequest.Row(1L, null, "NEW", null, null, null)));
            case "new" -> request.setItems(List.of(new GrReplaceItemsRequest.Row(1L, "OLD", null, null, null, null)));
            case "id" -> request.setItems(List.of(new GrReplaceItemsRequest.Row(0L, "OLD", "NEW", null, null, null)));
            case "large" -> request.setItems(Collections.nCopies(201, line));
            case "null" -> request = null;
            default -> throw new IllegalStateException(field);
        }
        GrReplaceItemsRequest input = request;
        assertThatThrownBy(() -> service.replace(RequestContext.of(137L, "test"), input))
                .isInstanceOf(field.equals("key") || field.equals("null")
                        ? IllegalArgumentException.class : InventoryWorkspaceValidationException.class);
        verifyNoInteractions(jdbc, po, replay);
    }
}
