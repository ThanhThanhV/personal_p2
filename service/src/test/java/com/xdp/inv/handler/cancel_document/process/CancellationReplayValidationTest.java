package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import com.xdp.scm_inv.sdk.dto.LotHistoryDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CancellationReplayValidationTest {
    private static final Instant DATE = Instant.parse("2026-10-28T01:00:00Z");
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final Connection connection = mock(Connection.class);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final Map<String, List<Map<String, Object>>> results = new LinkedHashMap<>();
    private final MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
    private final InventoryCancellationPlanner planner = new InventoryCancellationPlanner(mdCatalog);

    @Test
    void currentWarehouseStockCanBeEnoughWhileCancellationMakesAnEarlierIssueNegative() {
        DocumentResult result = warehouseResult("10", "0");
        results.put("FROM scm_inv_service.item_warehouse_history", List.of(
                movement(1L, "GR-SOURCE", "10", "INCREASE", 0),
                movement(2L, "GI-USED", "8", "DECREASE", 1),
                movement(3L, "GR-LATER", "20", "INCREASE", 2)));
        assertThat(result.getItemWarehouses().getFirst().getAvailable()).isEqualByComparingTo("22");
        assertFailure(result, "8404", "TPS-TEST - Vật tư kiểm thử", "GI-USED", "-8");
    }

    @Test
    void errorShowsTheFailingMovementTimeInVietnamRatherThanTheHistoryCreationTime() {
        DocumentResult result = warehouseResult("10", "0");
        Map<String, Object> issue = new HashMap<>(movement(2L, "GI-USED", "8", "DECREASE", 17));
        issue.put("create_date", DATE.plusSeconds(21 * 3600L));
        results.put("FROM scm_inv_service.item_warehouse_history", List.of(
                movement(1L, "GR-SOURCE", "10", "INCREASE", 0), issue,
                movement(3L, "GR-LATER", "20", "INCREASE", 20)));

        assertThatThrownBy(() -> run(result)).isInstanceOfSatisfying(BusinessException.class, failure -> {
            assertThat(failure.getCode()).isEqualTo("8404");
            assertThat(failure.getArgs()).contains("GI-USED", "29/10/2026 01:00:00 GMT+7", "-8")
                    .doesNotContain("29/10/2026 05:00:00 GMT+7");
        });
    }

    @Test
    void reservationIsCheckedAgainstTheReplayedOnHand() {
        DocumentResult result = warehouseResult("5", "8");
        results.put("FROM scm_inv_service.item_warehouse_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        assertFailure(result, "8405", "KHO-TEST", "5", "8");
    }

    @Test
    void lotQuantityIsCheckedAtEveryHistoricalMovement() {
        DocumentResult result = lotResult("10", "1", "30");
        results.put("FROM scm_inv_service.lot_history", List.of(
                movement(1L, "GR-SOURCE", "10", "INCREASE", 0),
                movement(2L, "GI-USED", "8", "DECREASE", 1),
                movement(3L, "GR-LATER", "20", "INCREASE", 2)));
        assertFailure(result, "8406", "LOT-TEST", "GI-USED", "-8");
    }

    @Test
    void lotValueCanBecomeNegativeEvenWhenTheRemainingQuantityIsPositive() {
        DocumentResult result = lotResult("5", "10", "10");
        results.put("FROM scm_inv_service.lot_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        assertFailure(result, "8407", "LOT-TEST", "10", "50", "-40");
    }

    @Test
    void originalLotReceiptQuantityCannotBeOverReversed() {
        DocumentResult result = lotResult("3", "1", "2");
        results.put("FROM scm_inv_service.lot_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        assertFailure(result, "8408", "LOT-TEST", "2", "3");
    }

    @Test
    void warehouseErrorLoadsNamesFromTheMdBatchWhenTheEntitySnapshotOnlyContainsIds() {
        DocumentResult result = warehouseResult("5", "8");
        ItemWarehouseDTO master = result.getItemWarehouses().getFirst();
        master.setItemCode(null);
        master.setItemName(null);
        master.setWarehouseCode(null);
        results.put("FROM scm_inv_service.item_warehouse w", List.of(Map.of(
                "id", 10L, "item_code", "TPS-TEST", "item_name", "Vật tư kiểm thử",
                "warehouse_code", "KHO-DB", "location_code", "LOC-DB")));
        results.put("FROM scm_inv_service.item_warehouse_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        assertFailure(result, "8405", "TPS-TEST - Vật tư kiểm thử", "KHO-DB / LOC-DB");
    }

    @Test
    void lotErrorLoadsTheItemNameInsteadOfAssumingTheProjectionContainsIt() {
        DocumentResult result = lotResult("5", "10", "10");
        result.getLotMasters().getFirst().setItemName(null);
        results.put("FROM scm_inv_service.lot_master l", List.of(Map.of(
                "id", 10L, "item_code", "TPS-TEST", "item_name", "Vật tư kiểm thử")));
        results.put("FROM scm_inv_service.lot_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        assertFailure(result, "8407", "TPS-TEST - Vật tư kiểm thử", "LOT-TEST");
    }

    @Test
    void siteErrorGetsNamesFromTheMdBatchBeforeReplayingTheTimeline() {
        DocumentResult result = siteResult("5");
        ItemSiteDTO master = result.getItemSites().getFirst();
        master.setItemCode(null);
        master.setItemName(null);
        master.setSiteCode(null);
        results.put("SELECT s.id, i.pricing_method", List.of(Map.of(
                "id", 10L, "pricing_method", "FIFO", "item_code", "TPS-TEST",
                "item_name", "Vật tư kiểm thử", "site_code", "NM-DB")));
        results.put("FROM scm_inv_service.item_site_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        results.put("WITH movement_value", List.of(cost(1L, "10", "1"), cost(4L, "5", "10")));
        assertFailure(result, "8410", "TPS-TEST - Vật tư kiểm thử", "NM-DB");
    }

    @Test
    void wacChecksNegativeQuantityInTheEarlierTimeline() {
        DocumentResult result = siteResult("10");
        results.put("FROM scm_inv_service.item_site_history", List.of(
                movement(1L, "GR-SOURCE", "10", "INCREASE", 0),
                movement(2L, "GI-USED", "8", "DECREASE", 1),
                movement(3L, "GR-LATER", "20", "INCREASE", 2)));
        results.put("WITH movement_value", List.of(cost(1L, "10", "10"), cost(2L, "8", "10"),
                cost(3L, "20", "10"), cost(4L, "10", "10")));
        assertFailure(result, "8410", "GI-USED", "-8", "NM-TEST");
    }

    @Test
    void wacChecksNegativeValueEvenIfFiveUnitsWouldRemain() {
        DocumentResult result = siteResult("5");
        results.put("FROM scm_inv_service.item_site_history",
                List.of(movement(1L, "GR-SOURCE", "10", "INCREASE", 0)));
        results.put("WITH movement_value", List.of(cost(1L, "10", "1"), cost(4L, "5", "10")));
        assertFailure(result, "8410", "TPS-TEST - Vật tư kiểm thử", "5", "-40");
    }

    @Test
    void missingStandardCostHasAnActionableItemAndSiteError() {
        DocumentResult result = siteResult("5");
        results.put("SELECT s.id, i.pricing_method", List.of(new HashMap<>(Map.of(
                "id", 10L, "pricing_method", "STANDARD_COST"))));
        assertFailure(result, "8409", "TPS-TEST - Vật tư kiểm thử", "NM-TEST");
    }

    @Test
    void validReplayCalculatesStockWithoutExecutingAnyDatabaseUpdate() {
        DocumentResult result = warehouseResult("5", "0");
        results.put("FROM scm_inv_service.item_warehouse_history",
                List.of(movement(1L, "GR-SOURCE", "20", "INCREASE", 0)));
        run(result);
        assertThat(result.getItemWarehouses().getFirst().getOnHand()).isEqualByComparingTo("15");
        assertThat(result.getItemWarehouses().getFirst().getAvailable()).isEqualByComparingTo("15");
        assertThat(result.getItemWarehouseHistories().getFirst().getAvailable()).isEqualByComparingTo("15");
    }

    @Test
    void previewUsingTheSourceHeaderAndSavedCancellationProduceTheSameWac() {
        results.put("FROM scm_inv_service.item_site_history", List.of(
                movement(1L, "GR-SOURCE", "10", "INCREASE", 0),
                movement(3L, "GR-LATER", "20", "INCREASE", 1),
                movement(2L, "GI-USED", "8", "DECREASE", 2)));
        results.put("WITH movement_value", List.of(cost(1L, "10", "10"), cost(3L, "20", "20"),
                cost(2L, "8", "10"), cost(4L, "5", "10")));
        DocumentResult preview = siteResult("5");
        preview.getItemSiteHistories().getFirst().setInvHeaderId(1L);
        DocumentResult persistedCancel = siteResult("5");

        run(preview);
        run(persistedCancel);

        ItemSiteDTO expected = persistedCancel.getItemSites().getFirst();
        assertThat(preview.getItemSites().getFirst().getAvailable()).isEqualByComparingTo("17");
        assertThat(preview.getItemSites().getFirst().getAverageCost()).isEqualByComparingTo("18");
        assertThat(preview.getItemSites().getFirst().getAvailable()).isEqualByComparingTo(expected.getAvailable());
        assertThat(preview.getItemSites().getFirst().getAverageCost()).isEqualByComparingTo(expected.getAverageCost());
    }

    private void assertFailure(DocumentResult result, String code, Object... details) {
        assertThatThrownBy(() -> run(result)).isInstanceOfSatisfying(BusinessException.class, failure -> {
            assertThat(failure.getCode()).isEqualTo(code);
            assertThat(failure.getArgs()).contains(details);
            assertThat(failure.getArgs()).contains("TPS-TEST - Vật tư kiểm thử");
        });
    }

    private void run(DocumentResult result) {
        when(mdCatalog.enrichCatalogRows(org.mockito.ArgumentMatchers.eq(context), org.mockito.ArgumentMatchers.anyCollection()))
                .thenAnswer(call -> {
                    List<Map<String, Object>> configs = results.getOrDefault("SELECT s.id, i.pricing_method", List.of());
                    Map<String, Object> config = configs.isEmpty() ? Map.of() : configs.getFirst();
                    List<Map<String, Object>> warehouseConfigs = results.getOrDefault("FROM scm_inv_service.item_warehouse w", List.of());
                    Map<String, Object> warehouseConfig = warehouseConfigs.isEmpty() ? Map.of() : warehouseConfigs.getFirst();
                    java.util.Collection<?> rows = call.getArgument(1);
                    for (Object row : rows) {
                        BeanWrapper bean = new BeanWrapperImpl(row);
                        bean.setPropertyValue("itemCode", "TPS-TEST");
                        bean.setPropertyValue("itemName", "Vật tư kiểm thử");
                        if (bean.isWritableProperty("warehouseCode") && warehouseConfig.containsKey("warehouse_code")) {
                            bean.setPropertyValue("warehouseCode", warehouseConfig.get("warehouse_code"));
                        }
                        if (bean.isWritableProperty("locationCode") && warehouseConfig.containsKey("location_code")) {
                            bean.setPropertyValue("locationCode", warehouseConfig.get("location_code"));
                        }
                        if (bean.isWritableProperty("siteCode") && (config.containsKey("site_code") || bean.getPropertyValue("siteCode") == null)) {
                            bean.setPropertyValue("siteCode", config.getOrDefault("site_code", "NM-TEST"));
                        }
                    }
                    return Map.of(20L, ItemDTO.builder().id(20L)
                            .pricingMethod(config.getOrDefault("pricing_method", "FIFO").toString())
                            .standardCost((BigDecimal) config.get("standard_cost")).build());
                });
        results.put("FROM scm_inv_service.inv_header h", List.of(
                Map.of("id", 1L, "effective_date", DATE, "create_date", DATE,
                        "code", "GR-SOURCE", "transaction", "GR", "trans_type", "GR"),
                Map.of("id", 4L, "effective_date", DATE, "create_date", DATE.plusSeconds(10_800),
                        "code", "CANCEL-TEST", "transaction", "GR", "trans_type", "GR")));
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            return results.entrySet().stream().filter(entry -> sql.contains(entry.getKey()))
                    .findFirst().map(Map.Entry::getValue).orElse(List.of());
        });
        try (MockedStatic<CancellationSql> sql = mockStatic(CancellationSql.class)) {
            sql.when(() -> CancellationSql.jdbc(connection)).thenReturn(jdbc);
            try {
                planner.prepare(connection, context, result);
            } finally {
                verify(jdbc, atLeastOnce()).queryForList(anyString(), anyMap());
                verifyNoMoreInteractions(jdbc);
            }
        }
    }

    private static DocumentResult warehouseResult(String cancelQuantity, String allocated) {
        DocumentResult result = new DocumentResult();
        result.setItemWarehouses(List.of(ItemWarehouseDTO.builder().id(10L).itemId(20L)
                .itemCode("TPS-TEST").itemName("Vật tư kiểm thử").warehouseCode("KHO-TEST").unit("KG")
                .onHand(new BigDecimal("22")).available(new BigDecimal("22"))
                .allocated(new BigDecimal(allocated)).build()));
        result.setItemWarehouseHistories(List.of(ItemWarehouseHistoryDTO.builder().id(100L)
                .itemWarehouseId(10L).invHeaderId(4L).quantity(new BigDecimal(cancelQuantity))
                .command("DECREASE").transDate(DATE).createDate(DATE.plusSeconds(10_800)).build()));
        return result;
    }

    private static DocumentResult lotResult(String cancelQuantity, String cost, String receiptQuantity) {
        DocumentResult result = new DocumentResult();
        result.setLotMasters(List.of(LotMasterDTO.builder().id(10L).itemId(20L).itemCode("TPS-TEST")
                .itemName("Vật tư kiểm thử").code("LOT-TEST").unit("KG")
                .quantity(new BigDecimal(receiptQuantity)).available(new BigDecimal("22")).build()));
        result.setLotHistories(List.of(LotHistoryDTO.builder().id(100L).lotId(10L).invHeaderId(4L)
                .action("GR").quantity(new BigDecimal(cancelQuantity)).unitCost(new BigDecimal(cost))
                .command("DECREASE").transDate(DATE).createDate(DATE.plusSeconds(10_800)).build()));
        return result;
    }

    private static DocumentResult siteResult(String cancelQuantity) {
        DocumentResult result = new DocumentResult();
        result.setItemSites(List.of(ItemSiteDTO.builder().id(10L).itemId(20L).itemCode("TPS-TEST")
                .itemName("Vật tư kiểm thử").siteCode("NM-TEST").unit("KG")
                .available(new BigDecimal("22")).averageCost(BigDecimal.TEN).build()));
        result.setItemSiteHistories(List.of(ItemSiteHistoryDTO.builder().id(100L).itemSiteId(10L)
                .invHeaderId(4L).action("GR").type("GR").quantity(new BigDecimal(cancelQuantity))
                .command("DECREASE").createDate(DATE.plusSeconds(10_800)).build()));
        return result;
    }

    private static Map<String, Object> movement(long id, String code, String quantity, String command, int hour) {
        return Map.ofEntries(Map.entry("id", id), Map.entry("inv_header_id", id),
                Map.entry("header_code", code), Map.entry("item_warehouse_id", 10L),
                Map.entry("lot_id", 10L), Map.entry("item_site_id", 10L),
                Map.entry("quantity", new BigDecimal(quantity)), Map.entry("unit_cost", BigDecimal.ONE),
                Map.entry("command", command), Map.entry("movement_date", DATE.plusSeconds(hour * 3600L)),
                Map.entry("create_date", DATE.plusSeconds(hour * 3600L)),
                Map.entry("transaction", "DECREASE".equals(command) ? "GI" : "GR"),
                Map.entry("trans_type", "DECREASE".equals(command) ? "GI-SO" : "GR"));
    }

    private static Map<String, Object> cost(long headerId, String quantity, String unitCost) {
        BigDecimal qty = new BigDecimal(quantity);
        return Map.of("inv_header_id", headerId, "item_site_id", 10L, "qty", qty,
                "amount", qty.multiply(new BigDecimal(unitCost)));
    }
}
