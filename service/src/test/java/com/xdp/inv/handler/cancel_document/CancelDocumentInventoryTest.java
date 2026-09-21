package com.xdp.inv.handler.cancel_document;

/**
 * LUONG HUY CHUNG TU V1 DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG CHI SU DUNG LUONG HUY CHUNG TU PHIEN BAN 2.
 *
 *
import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.gi.GIDocumentHandler;
import com.xdp.inv.handler.cancel_document.gr.GRDocumentHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SuppressWarnings({"deprecation", "removal"})
class CancelDocumentInventoryTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    @Test
    void cancelGrMissingItemWarehouseReturnsBusinessErrorInsteadOfNullPointer() {
        TestGRDocumentHandler handler = new TestGRDocumentHandler();
        InvTransactionDTO transaction = transaction();

        BasicInfoResponse response = BasicInfoResponse.builder()
                .lotMasterMap(Map.of("LOT-01", lot()))
                .itemMap(Map.of("ITEM-01", item()))
                .lotTransactionGroupMap(new HashMap<>())
                .itemWarehouseMap(new HashMap<>())
                .restoreQtyByMap(new HashMap<>())
                .build();

        assertThrows(BusinessException.class,
                () -> handler.validate(CONTEXT, transaction, response));
    }

    @Test
    void cancelGrDecreasesWarehouseStock() {
        TestGRDocumentHandler handler = new TestGRDocumentHandler();
        assertWarehouseMovement(handler, new BigDecimal("7"));
    }

    @Test
    void cancelGiIncreasesWarehouseStock() {
        TestGIDocumentHandler handler = new TestGIDocumentHandler();
        assertWarehouseMovement(handler, new BigDecimal("13"));
    }

    @Test
    void cancelGrHistoryKeepsTheAlreadyDecreasedItemSiteAvailable() {
        TestGRDocumentHandler handler = new TestGRDocumentHandler();
        InvHeaderDTO cancelHeader = new InvHeaderDTO();
        cancelHeader.setId(51L);
        cancelHeader.setCreateDate(Instant.now());

        InvTransactionDTO transaction = transaction();
        transaction.setId(61L);
        transaction.setInvHeaderId(cancelHeader.getId());

        ItemSiteDTO itemSite = new ItemSiteDTO();
        itemSite.setId(71L);
        itemSite.setItemId(transaction.getItemId());
        itemSite.setSiteId(0L);
        itemSite.setUnit("EA");
        itemSite.setAvailable(BigDecimal.TEN);
        itemSite.setAverageCost(BigDecimal.TEN);

        ItemWarehouseDTO warehouse = warehouse();
        warehouse.setAvailable(new BigDecimal("7"));
        String itemSiteKey = AbstractDocumentHandler.buildKeyItemSite(true, transaction);
        BasicInfoResponse response = BasicInfoResponse.builder()
                .isCompany(true)
                .headerMap(Map.of(cancelHeader.getId(), cancelHeader))
                .transactionGroupMap(Map.of(cancelHeader.getId(), List.of(transaction)))
                .itemMap(Map.of(transaction.getItemCode(), item()))
                .itemSiteMap(new HashMap<>(Map.of(itemSiteKey, itemSite)))
                .itemWarehouseMap(Map.of(AbstractDocumentHandler.buildKeyItemWarehouse(transaction), warehouse))
                .build();
        DocumentResult result = new DocumentResult();

        handler.recalculateSites(CONTEXT, response, result);

        assertEquals(new BigDecimal("7"), itemSite.getAvailable());
        assertEquals(1, result.getItemSiteHistories().size());
        assertEquals(new BigDecimal("7"), result.getItemSiteHistories().getFirst().getAvailable());
        assertEquals(new BigDecimal("3"), result.getItemSiteHistories().getFirst().getQuantity());
    }

    @Test
    void transactionAndItemWarehouseBuildTheSameKeyWithLocation() {
        assertEquals(
                AbstractDocumentHandler.buildKeyItemWarehouse(warehouse()),
                AbstractDocumentHandler.buildKeyItemWarehouse(transaction())
        );
    }

    @Test
    void transactionAndItemWarehouseBuildTheSameKeyWithoutLocation() {
        InvTransactionDTO transaction = transaction();
        transaction.setLocationId(null);
        ItemWarehouseDTO warehouse = warehouse();
        warehouse.setLocationId(null);

        assertEquals(
                AbstractDocumentHandler.buildKeyItemWarehouse(warehouse),
                AbstractDocumentHandler.buildKeyItemWarehouse(transaction)
        );
    }

    private void assertWarehouseMovement(TestInventoryMovement handler, BigDecimal expected) {
        InvTransactionDTO transaction = transaction();
        ItemWarehouseDTO warehouse = warehouse();
        Map<String, ItemWarehouseDTO> warehouses = new HashMap<>();
        warehouses.put(AbstractDocumentHandler.buildKeyItemWarehouse(transaction), warehouse);
        BasicInfoResponse response = BasicInfoResponse.builder().itemWarehouseMap(warehouses).build();

        assertDoesNotThrow(() -> handler.move(CONTEXT, transaction, new BigDecimal("3"), response));
        assertEquals(expected, warehouse.getAvailable());
        assertEquals(expected, warehouse.getOnHand());
    }

    private InvTransactionDTO transaction() {
        InvTransactionDTO dto = new InvTransactionDTO();
        dto.setItemId(11L);
        dto.setItemCode("ITEM-01");
        dto.setSiteId(21L);
        dto.setWarehouseId(31L);
        dto.setWarehouseCode("WH-01");
        dto.setLocationId(41L);
        dto.setLotCode("LOT-01");
        dto.setUnit("EA");
        dto.setUnitBase("EA");
        dto.setQuantity(new BigDecimal("3"));
        return dto;
    }

    private ItemWarehouseDTO warehouse() {
        ItemWarehouseDTO dto = new ItemWarehouseDTO();
        dto.setItemId(11L);
        dto.setSiteId(21L);
        dto.setWarehouseId(31L);
        dto.setLocationId(41L);
        dto.setUnit("EA");
        dto.setAvailable(BigDecimal.TEN);
        dto.setOnHand(BigDecimal.TEN);
        return dto;
    }

    private ItemDTO item() {
        ItemDTO dto = new ItemDTO();
        dto.setUnit("EA");
        return dto;
    }

    private LotMasterDTO lot() {
        LotMasterDTO dto = new LotMasterDTO();
        dto.setCode("LOT-01");
        dto.setStatus(1);
        dto.setAvailable(BigDecimal.TEN);
        return dto;
    }

    private interface TestInventoryMovement {
        void move(RequestContext context, InvTransactionDTO transaction, BigDecimal quantity,
                  BasicInfoResponse response);
    }

    private static class TestGRDocumentHandler extends GRDocumentHandler implements TestInventoryMovement {
        void validate(RequestContext context, InvTransactionDTO transaction, BasicInfoResponse response) {
            validateTransaction(context, 1, new InvHeaderDTO(), transaction, response);
        }

        void recalculateSites(RequestContext context, BasicInfoResponse response, DocumentResult result) {
            recalculateItemSite(context, response, result);
        }

        @Override
        public void move(RequestContext context, InvTransactionDTO transaction, BigDecimal quantity,
                         BasicInfoResponse response) {
            updateItemWarehouseBase(context, transaction, quantity, response);
        }
    }

    private static class TestGIDocumentHandler extends GIDocumentHandler implements TestInventoryMovement {
        @Override
        public void move(RequestContext context, InvTransactionDTO transaction, BigDecimal quantity,
                         BasicInfoResponse response) {
            updateItemWarehouseBase(context, transaction, quantity, response);
        }
    }
}

 */
