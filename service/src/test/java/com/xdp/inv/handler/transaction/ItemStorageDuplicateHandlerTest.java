package com.xdp.inv.handler.transaction;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ItemStorageDuplicateHandlerTest {

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT", "TRANSFER"})
    void saveReturnsRowErrorBeforeProcessingSecondDuplicateForEveryTransaction(String transaction) {
        CountingBusiness business = new CountingBusiness();
        RefTransactionResponse refs = references();
        InvTransactionDTO first = row(1L, null);
        InvTransactionDTO second = row(2L, null);
        second.setItemId(null);
        second.setWarehouseId(null);
        second.setSiteId(null);
        second.setUnit("BOX");
        second.setQuantity(BigDecimal.TEN);
        second.setLotId(999L);
        second.setRefId(888L);
        Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();

        business.processBusiness(null, InvHeader.builder().code("INV-1").transaction(transaction).build(),
                TransactionRequest.<InvTransactionDTO>builder().showError(true)
                        .transactions(List.of(first, second)).build(), refs, errors);

        assertThat(business.processed).containsExactly(1L);
        assertThat(errors).containsOnlyKeys(2L);
        assertThat(errors.get(2L)).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo("item");
            assertThat(error.getMessage()).isNotBlank();
        });
    }

    @ParameterizedTest
    @CsvSource({",,false", ",0,false", "40,40,false", ",40,true", "40,41,true"})
    void warehouseAndLocationBucketsHaveIndependentIdentity(String first, String second, boolean allowed) {
        CountingBusiness business = new CountingBusiness();
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .transactions(List.of(row(1L, number(first)), row(2L, number(second)))).build();
        Runnable save = () -> business.processBusiness(null,
                InvHeader.builder().transaction("GI").code("GI-1").build(), request, references(), new HashMap<>());
        if (allowed) {
            save.run();
            assertThat(business.processed).containsExactly(1L, 2L);
        } else {
            assertThatThrownBy(save::run).isInstanceOfSatisfying(BusinessException.class,
                    failure -> assertThat(failure.getCode()).isEqualTo("8423"));
            assertThat(business.processed).containsExactly(1L);
        }
    }

    @Test
    void unchangedStoredRowAlsoOccupiesTheBucketButAReplacementDoesNotSeedItsOldBucket() {
        RefTransactionResponse refs = references();
        refs.getItemStorageDuplicates().seed(20L, 30L, 35L, null);
        CountingBusiness business = new CountingBusiness();
        assertThatThrownBy(() -> business.processBusiness(null,
                InvHeader.builder().transaction("GR").build(),
                TransactionRequest.<InvTransactionDTO>builder().transactions(List.of(row(2L, null))).build(),
                refs, new HashMap<>())).isInstanceOf(BusinessException.class);
        assertThat(business.processed).isEmpty();

        // BaseTransactionHandler không seed dòng đang sửa/xóa; chỉ một dòng trong ảnh cuối vẫn được lưu.
        business.processBusiness(null, InvHeader.builder().transaction("GR").build(),
                TransactionRequest.<InvTransactionDTO>builder().transactions(List.of(row(2L, null))).build(),
                references(), new HashMap<>());
        assertThat(business.processed).containsExactly(2L);
    }

    @ParameterizedTest
    @ValueSource(longs = {30L, 31L})
    void sameItemAtAnotherWarehouseOrSiteRemainsValid(long secondSite) {
        CountingBusiness business = new CountingBusiness();
        RefTransactionResponse refs = references();
        refs.getWarehouseDTOMap().put("WH-2",
                WarehouseDTO.builder().id(36L).code("WH-2").siteId(secondSite).build());
        InvTransactionDTO second = row(2L, null);
        second.setWarehouseId(36L);
        second.setWarehouseCode("WH-2");
        second.setSiteId(secondSite);

        business.processBusiness(null, InvHeader.builder().transaction("GI").build(),
                TransactionRequest.<InvTransactionDTO>builder().transactions(List.of(row(1L, null), second)).build(),
                refs, new HashMap<>());
        assertThat(business.processed).containsExactly(1L, 2L);
    }

    private static Long number(String value) {
        return value == null ? null : Long.valueOf(value);
    }

    private static InvTransactionDTO row(long checkId, Long location) {
        return InvTransactionDTO.builder().checkId(checkId).itemId(20L).itemCode("ITEM-1")
                .siteId(30L).warehouseId(35L).warehouseCode("WH-1").locationId(location)
                .unit("EA").quantity(BigDecimal.ONE).build();
    }

    private static RefTransactionResponse references() {
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.setItemDTOMap(Map.of("ITEM-1", ItemDTO.builder().id(20L).code("ITEM-1").unit("EA").build()));
        refs.setWarehouseDTOMap(new HashMap<>(Map.of("WH-1",
                WarehouseDTO.builder().id(35L).code("WH-1").siteId(30L).build())));
        refs.setWarehouseLocationDTOByIdMap(Map.of(
                40L, WarehouseLocationDTO.builder().id(40L).level(1).warehouseId(35L).code("LOC-1").build(),
                41L, WarehouseLocationDTO.builder().id(41L).level(1).warehouseId(35L).code("LOC-2").build()));
        return refs;
    }

    private static class CountingBusiness extends AbstractBusinessHandler<InvTransactionDTO> {
        final List<Long> processed = new ArrayList<>();

        @Override
        protected void processRecord(RequestContext context, InvHeader header, InvTransactionDTO row,
                RefTransactionResponse refs, boolean showError, Map<Long, List<InfoMessageDTO>> errors) {
            processed.add(row.getCheckId());
        }
    }
}
