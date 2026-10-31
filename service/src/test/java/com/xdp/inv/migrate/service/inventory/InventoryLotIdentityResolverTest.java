package com.xdp.inv.migrate.service.inventory;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Xác minh tra lô cùng bucket/đơn vị và số dư RAM xuyên nhiều dòng, không gọi DB sau prepare. */
class InventoryLotIdentityResolverTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final InventoryLotIdentityResolver resolver = new InventoryLotIdentityResolver(jdbc);

    @Test
    void manyUnrelatedBucketsDoNotChangeUniqueLotResolutionOrTriggerPerLineIo() {
        List<Map<String, Object>> parents = new ArrayList<>();
        for (long item = 1; item <= 2000; item++) {
            parents.add(parent(item + 10000, item, "KG", 5));
        }
        Map<String, Object> issue = movement(7, "DECREASE", "KG", 3);
        prepare(List.of(issue), parents);

        resolver.resolve(issue);
        resolver.apply(issue, parent(10007, 7, "KG", 5));
        assertThat(issue.get("lot_id")).isEqualTo(10007L);

        Map<String, Object> second = movement(7, "DECREASE", "KG", 3);
        assertThatThrownBy(() -> resolver.resolve(second))
                .isInstanceOf(InventoryWorkspaceValidationException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void receiptCreatedInTheSamePageIsImmediatelyVisibleToTheNextIssue() {
        Map<String, Object> receipt = movement(7, "INCREASE", "KG", 5);
        receipt.put("header_transaction", "GR");
        Map<String, Object> issue = movement(7, "DECREASE", "KG", 5);
        prepare(List.of(receipt, issue), List.of());

        resolver.resolve(receipt);
        long lot = ((Number) receipt.get("lot_id")).longValue();
        resolver.apply(receipt, parent(lot, 7, "KG", 0));
        resolver.resolve(issue);

        assertThat(issue.get("lot_id")).isEqualTo(lot);
        verifyNoInteractions(jdbc);
    }

    @Test
    void multipleEligibleLotsRemainAmbiguousAndMustNeverChooseTheFirst() {
        Map<String, Object> issue = movement(7, "DECREASE", "KG", 3);
        prepare(List.of(issue), List.of(parent(11, 7, "KG", 5), parent(12, 7, "KG", 6)));
        assertThatThrownBy(() -> resolver.resolve(issue))
                .isInstanceOf(InventoryWorkspaceValidationException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void bucketIndexKeepsCaseInsensitiveUnitsAndExcludesDifferentWarehouseAndCatalog() {
        Map<String, Object> issue = movement(7, "DECREASE", "kg", 3);
        issue.put("lot_catalog_id", 50L);
        Map<String, Object> valid = parent(11, 7, "KG", 5);
        valid.put("lot_catalog_id", 50L);
        Map<String, Object> wrongWarehouse = parent(12, 7, "KG", 5);
        wrongWarehouse.put("warehouse_id", 99L);
        Map<String, Object> wrongCatalog = parent(13, 7, "KG", 5);
        wrongCatalog.put("lot_catalog_id", 51L);
        prepare(List.of(issue), List.of(valid, wrongWarehouse, wrongCatalog));

        resolver.resolve(issue);
        assertThat(issue.get("lot_id")).isEqualTo(11L);
        verifyNoInteractions(jdbc);
    }

    @Test
    void prepareForTheNextPageClearsThePreviousBucketIndex() {
        Map<String, Object> issue = movement(7, "DECREASE", "KG", 1);
        prepare(List.of(issue), List.of(parent(11, 7, "KG", 5)));
        resolver.resolve(issue);
        assertThat(issue.get("lot_id")).isEqualTo(11L);

        Map<String, Object> next = movement(7, "DECREASE", "KG", 1);
        prepare(List.of(next), List.of(parent(12, 7, "KG", 5)));
        resolver.resolve(next);
        assertThat(next.get("lot_id")).isEqualTo(12L);
        verifyNoInteractions(jdbc);
    }

    private void prepare(List<Map<String, Object>> movements, List<Map<String, Object>> parents) {
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of());
        resolver.prepare(137L, movements, parents);
        clearInvocations(jdbc);
    }

    private Map<String, Object> parent(long id, long item, String unit, int available) {
        Map<String, Object> result = movement(item, "INCREASE", unit, 0);
        result.put("id", id);
        result.put("available", BigDecimal.valueOf(available));
        result.put("unit_cost", BigDecimal.TEN);
        return result;
    }

    private Map<String, Object> movement(long item, String command, String unit, int quantity) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("item_id", item);
        result.put("site_id", 1L);
        result.put("warehouse_id", 2L);
        result.put("unit", unit);
        result.put("quantity", BigDecimal.valueOf(quantity));
        result.put("command", command);
        return result;
    }
}
