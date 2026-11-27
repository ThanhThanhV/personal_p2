package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ItemWarehouseAvailableValidationTest {

    private final ItemWarehouseService service = new ItemWarehouseService(mock(com.xdp.inv.repository.ItemWarehouseRepo.class),
            mock(MdInventoryCatalog.class));

    @Test
    void draftSaveAndImportUseAvailableNotOnHand() {
        InvTransactionDTO transaction = transaction();
        ItemWarehouseDTO warehouse = warehouse("10", "2");
        Map<String, ItemWarehouseDTO> warehouses = new HashMap<>();
        warehouses.put(service.buildItemWarehouseKey(transaction), warehouse);

        assertThatThrownBy(() -> service.validateAndConsumeAvailableInMemory(
                warehouses, transaction, new BigDecimal("3")))
                .isInstanceOf(BusinessException.class);

        assertThat(warehouse.getOnHand()).isEqualByComparingTo("10");
        assertThat(warehouse.getAvailable()).isEqualByComparingTo("2");
    }

    @Test
    void multipleRowsInOneRequestCannotReserveMoreThanAvailable() {
        InvTransactionDTO transaction = transaction();
        ItemWarehouseDTO warehouse = warehouse("10", "5");
        Map<String, ItemWarehouseDTO> warehouses = new HashMap<>();
        warehouses.put(service.buildItemWarehouseKey(transaction), warehouse);

        service.validateAndConsumeAvailableInMemory(warehouses, transaction, new BigDecimal("3"));
        assertThat(warehouse.getAvailable()).isEqualByComparingTo("2");

        assertThatThrownBy(() -> service.validateAndConsumeAvailableInMemory(
                warehouses, transaction, new BigDecimal("3")))
                .isInstanceOf(BusinessException.class);
    }

    private InvTransactionDTO transaction() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setUnitBase("KG");
        transaction.setItemId(500L);
        transaction.setSiteId(100L);
        transaction.setWarehouseId(200L);
        transaction.setLocationId(300L);
        return transaction;
    }

    private ItemWarehouseDTO warehouse(String onHand, String available) {
        ItemWarehouseDTO warehouse = new ItemWarehouseDTO();
        warehouse.setUnit("KG");
        warehouse.setItemId(500L);
        warehouse.setSiteId(100L);
        warehouse.setWarehouseId(200L);
        warehouse.setLocationId(300L);
        warehouse.setOnHand(new BigDecimal(onHand));
        warehouse.setAvailable(new BigDecimal(available));
        return warehouse;
    }
}
