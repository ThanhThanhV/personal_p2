package com.xdp.inv.handler.import_data.product;

import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.mrp.sdk.api.SharedPrdProdReceiptAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductionProductImportValidatorTest {

    private static final Long ORDER_ID = 100L;
    private static final Long ITEM_ID = 200L;
    private static final Long SITE_ID = 300L;

    @Mock
    private SharedPrdProdReceiptAPI receiptAPI;

    private ProductionProductImportValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ProductionProductImportValidator(receiptAPI);
    }

    @Test
    void resolvesCodeBeforeLockingAndValidatesConvertedBaseQuantity() {
        InvTransactionDTO line = line(null, ITEM_ID, SITE_ID, "6");
        line.setQuantity(BigDecimal.ONE);
        line.setUnit("BOX");
        when(receiptAPI.getOrdersByCodes(any(), any())).thenReturn(List.of(requirement("5")));

        validator.resolveProductionOrderIdsForLocking(
                RequestContext.of(137L, "tester"), List.of(header(line)));

        assertThat(line.getPrdOrdId()).isEqualTo(ORDER_ID);
        when(receiptAPI.calculateReceipts(any(), any())).thenReturn(List.of(requirement("5")));
        ImportErrors errors = new ImportErrors();
        validator.validate(RequestContext.of(137L, "tester"), List.of(header(line)), errors);
        assertThat(errors.getTransactions()).containsKey(1L);
    }

    @Test
    void rejectsItemOrSiteDifferentFromProductionOrder() {
        when(receiptAPI.calculateReceipts(any(), any())).thenReturn(List.of(requirement("5")));
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(line(ORDER_ID, ITEM_ID + 1, SITE_ID + 1, "1"))),
                errors);

        assertThat(errors.getTransactions()).containsKey(1L);
    }

    private InvHeaderDTO header(InvTransactionDTO line) {
        return InvHeaderDTO.builder().transactions(List.of(line)).build();
    }

    private InvTransactionDTO line(Long orderId, Long itemId, Long siteId, String quantity) {
        return InvTransactionDTO.builder()
                .checkId(1L)
                .prdOrdId(orderId)
                .prdOrdCode("LSX-001")
                .itemId(itemId)
                .itemCode("TP-001")
                .siteId(siteId)
                .siteCode("NM-001")
                .unitBase("EA")
                .baseQuantity(new BigDecimal(quantity))
                .build();
    }

    private PrdOrdReceiptDTO requirement(String available) {
        return PrdOrdReceiptDTO.builder()
                .productionOrderId(ORDER_ID)
                .productionOrderCode("LSX-001")
                .productItemId(ITEM_ID)
                .productItemCode("TP-001")
                .productUnit("EA")
                .productionSiteId(SITE_ID)
                .availableQuantity(new BigDecimal(available))
                .build();
    }
}
