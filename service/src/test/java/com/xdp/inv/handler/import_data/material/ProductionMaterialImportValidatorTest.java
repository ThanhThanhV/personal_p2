package com.xdp.inv.handler.import_data.material;

import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdIssueDTO;
import com.xdp.mrp.sdk.dto.inventory.SharedPageDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductionMaterialImportValidatorTest {

    private static final Long ORDER_ID = 100L;
    private static final Long ITEM_ID = 200L;
    private static final Long SITE_ID = 300L;

    @Mock
    private SharedPrdMatIssueAPI prdMatIssueAPI;

    private ProductionMaterialImportValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ProductionMaterialImportValidator(prdMatIssueAPI);
    }

    @Test
    void rejectsGroupedIssueQuantityAboveAvailable() {
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement("5", "2")));
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(line(1L, "3"), line(2L, "3"))),
                errors,
                false
        );

        assertThat(errors.getTransactions()).containsKeys(1L, 2L);
    }

    @Test
    void acceptsReturnQuantityWithinReturnable() {
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement("1", "4")));
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(line(1L, "4"))),
                errors,
                true
        );

        assertThat(errors.hasError()).isFalse();
    }

    @Test
    void validatesProductionAvailabilityWithConvertedBaseQuantity() {
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement("20", "20")));
        InvTransactionDTO transaction = line(1L, "24");
        transaction.setQuantity(new BigDecimal("2"));
        transaction.setUnit("BOX");
        transaction.setUnitBase("EA");
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(transaction)),
                errors,
                false
        );

        assertThat(errors.getTransactions()).containsKey(1L);
    }

    @Test
    void validatesReturnAvailabilityWithConvertedBaseQuantity() {
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement("20", "3")));
        InvTransactionDTO transaction = line(1L, "4");
        transaction.setQuantity(BigDecimal.ONE);
        transaction.setUnit("BOX");
        transaction.setUnitBase("EA");
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(transaction)),
                errors,
                true
        );

        assertThat(errors.getTransactions()).containsKey(1L);
    }

    @Test
    void rejectsMismatchedProductionOrderCode() {
        PrdOrdMatReqDTO requirement = requirement("10", "2");
        requirement.setProductionOrderCode("LSX-KHAC");
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement));
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(line(1L, "1"))),
                errors,
                false
        );

        assertThat(errors.getTransactions()).containsKey(1L);
    }

    @Test
    void rejectsInventorySiteDifferentFromProductionSite() {
        PrdOrdMatReqDTO requirement = requirement("10", "2");
        requirement.setProductionSiteId(SITE_ID + 1);
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement));
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(line(1L, "1"))),
                errors,
                false
        );

        assertThat(errors.getTransactions()).containsKey(1L);
    }

    @Test
    void resolvesProductionOrderIdFromCodeForImport() {
        InvTransactionDTO transaction = line(1L, "1");
        transaction.setPrdOrdId(null);
        mockProductionOrderSearch();
        when(prdMatIssueAPI.calculateMatReqs(any(), any()))
                .thenReturn(List.of(requirement("10", "2")));
        ImportErrors errors = new ImportErrors();

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(transaction)),
                errors,
                false
        );

        assertThat(errors.hasError()).isFalse();
        assertThat(transaction.getPrdOrdId()).isEqualTo(ORDER_ID);
    }

    @Test
    void resolvesProductionOrderIdBeforeImportLocking() {
        InvTransactionDTO transaction = line(1L, "1");
        transaction.setPrdOrdId(null);
        mockProductionOrderSearch();

        validator.resolveProductionOrderIdsForLocking(
                RequestContext.of(137L, "tester"),
                List.of(header(transaction))
        );

        assertThat(transaction.getPrdOrdId()).isEqualTo(ORDER_ID);
        assertThat(transaction.getPrdOrdCode()).isEqualTo("LSX-001");
    }

    private void mockProductionOrderSearch() {
        when(prdMatIssueAPI.searchPrdOrders(any(), any(), any()))
                .thenReturn(SharedPageDTO.<PrdOrdIssueDTO>builder()
                        .content(List.of(PrdOrdIssueDTO.builder()
                                .productionOrderId(ORDER_ID)
                                .productionOrderCode("LSX-001")
                                .build()))
                        .page(0)
                        .pageSize(100)
                        .total(1L)
                        .build());
    }

    @Test
    void splitsLargeImportByMrpApiLimit() {
        when(prdMatIssueAPI.calculateMatReqs(any(), any())).thenReturn(List.of());
        List<InvTransactionDTO> transactions = new ArrayList<>();
        for (long index = 1L; index <= 101L; index++) {
            transactions.add(InvTransactionDTO.builder()
                    .checkId(index)
                    .prdOrdId(index)
                    .prdOrdCode("LSX-" + index)
                    .itemId(ITEM_ID)
                    .siteId(SITE_ID)
                    .baseQuantity(BigDecimal.ONE)
                    .build());
        }

        validator.validate(
                RequestContext.of(137L, "tester"),
                List.of(header(transactions.toArray(InvTransactionDTO[]::new))),
                new ImportErrors(),
                false
        );

        verify(prdMatIssueAPI, times(2)).calculateMatReqs(any(), any());
    }

    private InvHeaderDTO header(InvTransactionDTO... transactions) {
        return InvHeaderDTO.builder().transactions(List.of(transactions)).build();
    }

    private InvTransactionDTO line(Long checkId, String quantity) {
        return InvTransactionDTO.builder()
                .checkId(checkId)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-001")
                .itemId(ITEM_ID)
                .itemCode("NVL-001")
                .siteId(SITE_ID)
                .siteCode("NM-001")
                .baseQuantity(new BigDecimal(quantity))
                .build();
    }

    private PrdOrdMatReqDTO requirement(String available, String returnable) {
        return PrdOrdMatReqDTO.builder()
                .productionOrderId(ORDER_ID)
                .productionOrderCode("LSX-001")
                .productionSiteId(SITE_ID)
                .materials(List.of(PrdOrdMatReqLineDTO.builder()
                        .materialId(ITEM_ID)
                        .materialCode("NVL-001")
                        .availableQuantity(new BigDecimal(available))
                        .returnableQuantity(new BigDecimal(returnable))
                        .build()))
                .build();
    }
}
