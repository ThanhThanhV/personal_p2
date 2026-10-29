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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class GrItemReplacementRequestTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final GrPoMigrationReferenceSupport po = mock(GrPoMigrationReferenceSupport.class);
    private final InventoryResyncReplayService replay = mock(InventoryResyncReplayService.class);
    private final GrItemReplacementService service = new GrItemReplacementService(jdbc, new ObjectMapper(),
            mock(RedisLockService.class), mock(InventoryResyncLockService.class), replay,
            mock(GrItemReplacementGuard.class), po, mock(AccountUsageValidator.class), mock(HistoricalStockValidator.class));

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
