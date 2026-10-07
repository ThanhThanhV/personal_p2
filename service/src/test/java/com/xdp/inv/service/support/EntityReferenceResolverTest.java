package com.xdp.inv.service.support;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EntityReferenceResolverTest {

    private final EntityReferenceResolver resolver = new EntityReferenceResolver(null, null, null, null);

    @Test
    void resolvesByIdWhenCodeIsMissing() {
        RefTransactionResponse references = references();
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setItemId(11L);
        transaction.setSiteId(21L);
        transaction.setWarehouseId(31L);

        resolver.resolve(transaction, references);

        assertEquals("ITEM-01", transaction.getItemCode());
        assertEquals("FIFO", transaction.getPricingMethod());
        assertEquals("SITE-01", transaction.getSiteCode());
        assertEquals("WH-01", transaction.getWarehouseCode());
    }

    @Test
    void validCodeTakesPriorityOverDifferentId() {
        RefTransactionResponse references = references();
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setItemCode("ITEM-01");
        transaction.setItemId(999L);
        transaction.setSiteCode("SITE-01");
        transaction.setSiteId(999L);
        transaction.setWarehouseCode("WH-01");
        transaction.setWarehouseId(999L);

        resolver.resolve(transaction, references);

        assertEquals(11L, transaction.getItemId());
        assertEquals(21L, transaction.getSiteId());
        assertEquals(31L, transaction.getWarehouseId());
    }

    private RefTransactionResponse references() {
        ItemDTO item = new ItemDTO();
        item.setId(11L);
        item.setCode("ITEM-01");
        item.setPricingMethod("FIFO");

        SiteDTO site = new SiteDTO();
        site.setId(21L);
        site.setCode("SITE-01");

        WarehouseDTO warehouse = new WarehouseDTO();
        warehouse.setId(31L);
        warehouse.setCode("WH-01");
        warehouse.setSiteId(21L);
        warehouse.setSiteCode("SITE-01");

        RefTransactionResponse references = new RefTransactionResponse();
        references.setItemDTOMap(Map.of(item.getCode(), item));
        references.setSiteDTOMap(Map.of(site.getCode(), site));
        references.setWarehouseDTOMap(Map.of(warehouse.getCode(), warehouse));
        return references;
    }
}
