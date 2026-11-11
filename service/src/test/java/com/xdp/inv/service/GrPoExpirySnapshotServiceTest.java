package com.xdp.inv.service;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExpiryPolicyHistoryDTO;
import com.xdp.md.sdk.dto.request.ItemRequests.ChildrenRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GrPoExpirySnapshotServiceTest {

    private final ItemSharedService history = mock(ItemSharedService.class);
    private final GrPoExpirySnapshotService service = new GrPoExpirySnapshotService(history);
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final Instant date = Instant.parse("2026-10-10T05:00:00Z");

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void verifiesCurrentPolicyWithoutReadingHistory(int schema) {
        ItemDTO item = item(1L, false);
        InvTransactionDTO line = line(item, schema);
        assertThat(service.verify(context, List.of(line), Map.of(10L, item), date)).containsExactly(100L);
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void pendingPoRetainsItsFrozenPolicyAfterItemChanges(int schema) {
        InvTransactionDTO line = line(item(1L, false), schema);
        Map<?, ?> original = new LinkedHashMap<>(ReceiptExpiryPolicy.snapshot(line));
        when(history.expiryHistoryV2(137L, "tester", new ChildrenRequest(Set.of(10L), Set.of(), null))).thenReturn(List.of(
                ItemExpiryPolicyHistoryDTO.builder().companyId(137L).itemId(10L).policyVersion(1L)
                        .expiryManaged(false).build()));
        assertThat(service.verify(context, List.of(line), Map.of(10L, item(2L, true)), date)).containsExactly(100L);
        verify(history).expiryHistoryV2(137L, "tester", new ChildrenRequest(Set.of(10L), Set.of(), null));
        verifyNoMoreInteractions(history);
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isEqualTo(original);
    }

    @Test
    void doesNotAcceptFabricatedOrMissingHistoricalPolicy() {
        InvTransactionDTO line = line(item(99L, false));
        assertThatThrownBy(() -> service.verify(context, List.of(line), Map.of(10L, item(2L, true)), date))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsUnfrozenOrLegacyMarkersFromSource() {
        InvTransactionDTO line = line(item(1L, false));
        line.getData().put(ReceiptExpiryPolicy.KEY, Map.of("schemaVersion", 2, "kind", "LEGACY_PRESERVED",
                "itemId", 10L, "timezone", "Asia/Ho_Chi_Minh", "frozen", true,
                "migrationId", "ITEM_EXPIRY_CUTOVER_V1"));
        assertThatThrownBy(() -> service.verify(context, List.of(line), Map.of(10L, item(1L, false)), date))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(history);
    }

    private InvTransactionDTO line(ItemDTO item) {
        return line(item, 3);
    }

    private InvTransactionDTO line(ItemDTO item, int schema) {
        InvTransactionDTO line = InvTransactionDTO.builder().id(100L).itemId(10L).itemCode("A").build();
        ReceiptExpiryPolicy.capture(line, null, item, date);
        ReceiptExpiryPolicy.freeze(line);
        if (schema < 3) {
            Map<String, Object> policy = new LinkedHashMap<>();
            ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
            policy.put("schemaVersion", schema);
            policy.put("managed", policy.remove("expiryManaged"));
            policy.put("method", policy.remove("expiryCalculationMethod"));
            policy.put("days", policy.remove("expiryDays"));
            policy.put("policyVersion", policy.remove("expiryPolicyVersion"));
            if (schema == 1) {
                policy.remove("kind");
            }
            line.getData().put(ReceiptExpiryPolicy.KEY, policy);
        }
        return line;
    }

    private static ItemDTO item(Long version, boolean managed) {
        return ItemDTO.builder().id(10L).code("A").expiryPolicyVersion(version).expiryManaged(managed)
                .expiryCalculationMethod(managed ? "TRANSACTION_DATE" : null).expiryDays(managed ? 30 : null).build();
    }
}
