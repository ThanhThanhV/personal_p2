package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvAccounting;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TransferV2InvariantValidatorTest {

    @Test
    void zeroValueQuantityOnlyTransferPassesSaveAndPersistedBoundaries() {
        RefTransactionResponse response = zeroValueResponse();
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"), lot(12L, "P1", "target", "10"));
        assertDoesNotThrow(() -> TransferV2InvariantValidator.validate(response, rows));

        InvTransaction transaction = InvTransaction.builder()
                .id(1L).itemId(100L).unit("EA").quantity(BigDecimal.TEN)
                .siteId(10L).warehouseId(20L).toSiteId(11L).toWarehouseId(21L)
                .pricingMethod("MOVING_AVERAGE").unitCost(BigDecimal.ZERO).totalAmount(BigDecimal.ZERO)
                .debit("156-DST").credit("156-SRC").build();
        List<InvAccounting> accounts = List.of(
                InvAccounting.builder().invTransactionId(1L).type("DEBIT")
                        .accounting("156-DST").amount(BigDecimal.ZERO).build(),
                InvAccounting.builder().invTransactionId(1L).type("CREDIT")
                        .accounting("156-SRC").amount(BigDecimal.ZERO).build());
        List<LotTransaction> persistedRows = List.of(
                persistedLot(11L, "P1", "source", 10L, 20L, 200L),
                persistedLot(12L, "P1", "target", 11L, 21L, 0L));
        assertDoesNotThrow(() -> TransferV2InvariantValidator.validatePersisted(
                List.of(transaction), persistedRows, accounts, response.getSiteDTOByIdMap(), ignored -> null));
        response.getSiteDTOByIdMap().get(11L).setConfig(Map.of("manage", List.of("quantity", "price")));
        assertThrows(BusinessException.class, () -> TransferV2InvariantValidator.validatePersisted(
                List.of(transaction), persistedRows, accounts, response.getSiteDTOByIdMap(), ignored -> null));
    }

    @Test
    void zeroValueStillRequiresBalancedAccountingAndPositiveMovement() {
        RefTransactionResponse response = zeroValueResponse();
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"), lot(12L, "P1", "target", "10"));
        response.getInvAccountingDTOs().removeLast();
        assertThrows(BusinessException.class, () -> TransferV2InvariantValidator.validate(response, rows));
        response.getInvAccountingDTOs().add(account("CREDIT"));
        response.getInvAccountingDTOs().getLast().setAmount(BigDecimal.ZERO);
        rows.getFirst().setQuantity(BigDecimal.ZERO);
        assertThrows(BusinessException.class, () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void zeroValueIsRejectedForPriceManagedOrUnknownSitesAndNegativeAmounts() {
        RefTransactionResponse response = zeroValueResponse();
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"), lot(12L, "P1", "target", "10"));
        response.getSiteDTOByIdMap().get(11L).setConfig(Map.of("manage", List.of("quantity", "price")));
        assertThrows(BusinessException.class, () -> TransferV2InvariantValidator.validate(response, rows));
        response.getSiteDTOByIdMap().get(11L).setConfig(Map.of());
        assertThrows(BusinessException.class, () -> TransferV2InvariantValidator.validate(response, rows));
        RefTransactionResponse negative = zeroValueResponse();
        negative.getInvTransactionDTOMap().get(1L).setTotalAmount(BigDecimal.ONE.negate());
        assertThrows(BusinessException.class, () -> TransferV2InvariantValidator.validate(negative, rows));
    }

    private RefTransactionResponse zeroValueResponse() {
        RefTransactionResponse response = response("10");
        response.getInvTransactionDTOMap().get(1L).setPricingMethod("MOVING_AVERAGE");
        response.getInvTransactionDTOMap().get(1L).setTotalAmount(BigDecimal.ZERO);
        response.getInvAccountingDTOs().forEach(account -> account.setAmount(BigDecimal.ZERO));
        response.setSiteDTOMap(Map.of(
                "SRC", SiteDTO.builder().id(10L).config(Map.of("manage", List.of("quantity"))).build(),
                "DST", SiteDTO.builder().id(11L).config(Map.of("manage", List.of("quantity"))).build()));
        return response;
    }

    @Test
    void acceptsMultipleBalancedLotPairsAndOneDebitCreditPair() {
        RefTransactionResponse response = response("10");
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "4"), lot(12L, "P1", "target", "4"),
                lot(13L, "P2", "source", "6"), lot(14L, "P2", "target", "6")
        );

        assertDoesNotThrow(() -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void acceptsSameSiteWarehouseMovementWithoutAccounting() {
        RefTransactionResponse response = response("10");
        InvTransactionDTO transaction = response.getInvTransactionDTOMap().get(1L);
        transaction.setToSiteId(transaction.getSiteId());
        transaction.setToWarehouseId(21L);
        transaction.setDebit(null);
        transaction.setCredit(null);
        response.getInvAccountingDTOs().clear();
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );
        rows.getLast().setSiteId(transaction.getSiteId());

        assertDoesNotThrow(() -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void rejectsSameSiteMovementWithAccountingRows() {
        RefTransactionResponse response = response("10");
        InvTransactionDTO transaction = response.getInvTransactionDTOMap().get(1L);
        transaction.setToSiteId(transaction.getSiteId());
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );
        rows.getLast().setSiteId(transaction.getSiteId());

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void persistedBoundaryAcceptsSameSiteMovementWithoutAccounting() {
        InvTransaction transaction = InvTransaction.builder()
                .id(1L).itemId(100L).invHeaderId(2L).unit("EA")
                .siteId(10L).warehouseId(20L)
                .toSiteId(10L).toWarehouseId(21L)
                .quantity(BigDecimal.TEN).unitCost(BigDecimal.TEN)
                .totalAmount(new BigDecimal("100"))
                .build();
        List<LotTransaction> rows = List.of(
                persistedLot(11L, "P1", "source", 10L, 20L, 200L),
                persistedLot(12L, "P1", "target", 10L, 21L, 0L)
        );

        assertDoesNotThrow(() -> TransferV2InvariantValidator.validatePersisted(
                List.of(transaction), rows, List.of()));
    }

    @Test
    void rejectsUnbalancedLotPair() {
        RefTransactionResponse response = response("10");
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"), lot(12L, "P1", "target", "9")
        );

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void nullBoundaryDataReturnsBusinessErrorInsteadOfTechnicalNullPointer() {
        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(null, List.of()));
        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(new RefTransactionResponse(), null));
        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validatePersisted(null, List.of(), List.of()));
    }

    @Test
    void nullPairCodeReturnsBusinessErrorInsteadOfGroupingFailure() {
        RefTransactionResponse response = response("10");
        LotTransactionDTO source = lot(11L, null, "source", "10");

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, List.of(
                        source, lot(12L, "P1", "target", "10"))));
    }

    @Test
    void rejectsNullOrNonPositiveLotQuantityBeforePersistence() {
        RefTransactionResponse response = response("10");
        LotTransactionDTO source = lot(11L, "P1", "source", "10");
        source.setQuantity(null);

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, List.of(
                        source, lot(12L, "P1", "target", "10"))));

        source.setQuantity(BigDecimal.ZERO);
        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, List.of(
                        source, lot(12L, "P1", "target", "10"))));
    }

    @Test
    void rejectsTransferWithoutBothAccountingCodes() {
        RefTransactionResponse response = response("10");
        response.getInvTransactionDTOMap().get(1L).setCredit(null);
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void rejectsAccountingWhoseCodeDoesNotMatchTransactionSide() {
        RefTransactionResponse response = response("10");
        response.getInvAccountingDTOs().stream()
                .filter(account -> "CREDIT".equals(account.getType()))
                .findFirst().orElseThrow().setAccounting("WRONG-CREDIT");
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void rejectsAccountingWithNonPositiveAmount() {
        RefTransactionResponse response = response("10");
        response.getInvAccountingDTOs().getFirst().setAmount(BigDecimal.ZERO);
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void acceptsZeroAccountingPairForNoCostItem() {
        RefTransactionResponse response = response("10");
        InvTransactionDTO transaction = response.getInvTransactionDTOMap().get(1L);
        transaction.setPricingMethod(ApplicationConstants.PricingMethod.NO_COST.getValue());
        transaction.setTotalAmount(BigDecimal.ZERO);
        response.getInvAccountingDTOs().forEach(account -> account.setAmount(BigDecimal.ZERO));
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );

        assertDoesNotThrow(() -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void rejectsWarehouseToLocationTransfer() {
        RefTransactionResponse response = response("10");
        response.getInvTransactionDTOMap().get(1L).setToLocationId(301L);
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );
        rows.getLast().setLocationId(301L);

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void rejectsTransferToTheSameStorageAtInvariantBoundary() {
        RefTransactionResponse response = response("10");
        InvTransactionDTO transaction = response.getInvTransactionDTOMap().get(1L);
        transaction.setToSiteId(transaction.getSiteId());
        transaction.setToWarehouseId(transaction.getWarehouseId());
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );
        rows.getLast().setSiteId(transaction.getSiteId());
        rows.getLast().setWarehouseId(transaction.getWarehouseId());

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void rejectsLotPairWhoseStorageDoesNotMatchTransaction() {
        RefTransactionResponse response = response("10");
        List<LotTransactionDTO> rows = List.of(
                lot(11L, "P1", "source", "10"),
                lot(12L, "P1", "target", "10")
        );
        rows.getFirst().setWarehouseId(999L);

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validate(response, rows));
    }

    @Test
    void persistedBoundaryRejectsMixedStorageLevelsBeforeApproval() {
        InvTransaction transaction = InvTransaction.builder()
                .id(1L).itemId(100L).invHeaderId(2L)
                .siteId(10L).warehouseId(20L).locationId(null)
                .toSiteId(11L).toWarehouseId(21L).toLocationId(301L)
                .quantity(BigDecimal.TEN)
                .build();

        assertThrows(BusinessException.class,
                () -> TransferV2InvariantValidator.validatePersisted(
                        List.of(transaction), List.of(), List.of()));
    }

    @Test
    void lotManagementFlagHasPriorityOverSpecificCostMethod() {
        assertDoesNotThrow(() -> {
            if (TransferV2TransactionBusiness.requiresSpecificLot(
                    false, ApplicationConstants.PricingMethod.LOT.getValue())) {
                throw new AssertionError("Non-lot-managed item must stay AUTO");
            }
            if (!TransferV2TransactionBusiness.requiresSpecificLot(
                    true, ApplicationConstants.PricingMethod.MANUAL_SPECIFIC_COST.getValue())) {
                throw new AssertionError("Lot-managed specific-cost item must require lot");
            }
            if (!TransferV2TransactionBusiness.sameStorageLevel(null, 0L)) {
                throw new AssertionError("Null and zero are both warehouse-level");
            }
            if (TransferV2TransactionBusiness.sameStorageLevel(null, 301L)) {
                throw new AssertionError("Warehouse and location levels must not be mixed");
            }
        });
    }

    private RefTransactionResponse response(String quantity) {
        BigDecimal value = new BigDecimal(quantity);
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(1L).itemId(100L).unit("EA")
                .quantity(value).totalAmount(new BigDecimal("100"))
                .siteId(10L).warehouseId(20L)
                .toSiteId(11L).toWarehouseId(21L)
                .debit("156-DST").credit("156-SRC")
                .build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.getInvTransactionDTOMap().put(1L, transaction);
        response.getInvAccountingDTOs().add(account("DEBIT"));
        response.getInvAccountingDTOs().add(account("CREDIT"));
        return response;
    }

    private InvAccountingDTO account(String type) {
        return InvAccountingDTO.builder()
                .invTransactionId(1L).type(type)
                .accounting("DEBIT".equals(type) ? "156-DST" : "156-SRC")
                .amount(new BigDecimal("100"))
                .build();
    }

    private LotTransactionDTO lot(Long id, String pair, String type, String quantity) {
        boolean target = "target".equals(type);
        return LotTransactionDTO.builder()
                .id(id).invTransactionId(1L).refCode(pair).refType(type)
                .itemId(100L).unit("EA").quantity(new BigDecimal(quantity))
                .siteId(target ? 11L : 10L)
                .warehouseId(target ? 21L : 20L)
                .lotId(target ? 0L : 200L)
                .build();
    }

    private LotTransaction persistedLot(
            Long id, String pair, String type,
            Long siteId, Long warehouseId, Long lotId
    ) {
        return LotTransaction.builder()
                .id(id).invTransactionId(1L).refCode(pair).refType(type)
                .itemId(100L).unit("EA").quantity(BigDecimal.TEN)
                .siteId(siteId).warehouseId(warehouseId).lotId(lotId)
                .build();
    }
}
