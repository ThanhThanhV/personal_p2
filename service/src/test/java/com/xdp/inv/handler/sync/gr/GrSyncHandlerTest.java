package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.service.GrPoReferenceService;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GrSyncHandlerTest {

    private final GrSyncHandler handler = new GrSyncHandler(org.mockito.Mockito.mock(GrPoReferenceService.class));

    @Test
    void usesUnitCostWhenFinalUnitCostIsMissing() {
        JsonObject source = transaction("10", null, "2", "20");
        InvTransactionDTO transaction = source.mapTo(InvTransactionDTO.class);

        handler.validateAndNormalizeGrTransaction(source, transaction);

        assertEquals(new BigDecimal("10"), transaction.getUnitCost());
        assertEquals(new BigDecimal("20"), transaction.getTotalAmount());
    }

    @Test
    void fallsBackToFinalUnitCostWhenUnitCostDoesNotMatch() {
        JsonObject source = transaction("10", "11", "2", "22");
        InvTransactionDTO transaction = source.mapTo(InvTransactionDTO.class);

        handler.validateAndNormalizeGrTransaction(source, transaction);

        assertEquals(new BigDecimal("11"), transaction.getUnitCost());
        assertEquals(new BigDecimal("22"), transaction.getTotalAmount());
    }

    @Test
    void keepsUnitCostWhenBothCostsArePresentAndUnitCostMatches() {
        JsonObject source = transaction("10", "11", "2", "20");
        InvTransactionDTO transaction = source.mapTo(InvTransactionDTO.class);

        handler.validateAndNormalizeGrTransaction(source, transaction);

        assertEquals(new BigDecimal("10"), transaction.getUnitCost());
        assertEquals(new BigDecimal("20"), transaction.getTotalAmount());
    }

    @Test
    void acceptsDiscountedGrTransactionUsingSnakeCaseFinalUnitCost() {
        JsonObject source = transaction("27000", null, "1", "25000.00011")
                .put("final_unit_cost", new BigDecimal("25000.00011"));
        InvTransactionDTO transaction = source.mapTo(InvTransactionDTO.class);

        handler.validateAndNormalizeGrTransaction(source, transaction);

        assertEquals(new BigDecimal("25000.00011"), transaction.getUnitCost());
        assertEquals(new BigDecimal("25000.00011"), transaction.getTotalAmount());
    }

    @Test
    void rejectsNullUnitCost() {
        JsonObject source = transaction(null, null, "2", "20");

        assertValidationCode(
                ApplicationConstants.ValidationCode.transaction_validate_not_blank_unit_cost,
                () -> handler.validateAndNormalizeGrTransaction(source, source.mapTo(InvTransactionDTO.class)));
    }

    @Test
    void rejectsMismatchedTotalAmount() {
        JsonObject source = transaction("10", null, "2", "19.99");

        assertValidationCode(
                ApplicationConstants.ValidationCode.transaction_validate_total_amount_mismatch,
                () -> handler.validateAndNormalizeGrTransaction(source, source.mapTo(InvTransactionDTO.class)));
    }

    @Test
    void rejectsTotalAmountWhenNeitherCostMatches() {
        JsonObject source = transaction("10", "11", "2", "19.99");

        assertValidationCode(
                ApplicationConstants.ValidationCode.transaction_validate_total_amount_mismatch,
                () -> handler.validateAndNormalizeGrTransaction(source, source.mapTo(InvTransactionDTO.class)));
    }

    @Test
    void rejectsNullQuantityAndTotalAmount() {
        JsonObject missingQuantity = transaction("10", null, null, "20");
        JsonObject missingTotal = transaction("10", null, "2", null);

        assertValidationCode(
                ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity,
                () -> handler.validateAndNormalizeGrTransaction(missingQuantity, missingQuantity.mapTo(InvTransactionDTO.class)));
        assertValidationCode(
                ApplicationConstants.ValidationCode.transaction_validate_not_blank_total_amount,
                () -> handler.validateAndNormalizeGrTransaction(missingTotal, missingTotal.mapTo(InvTransactionDTO.class)));
    }

    private void assertValidationCode(ApplicationConstants.ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }

    private JsonObject transaction(String unitCost, String finalUnitCost, String quantity, String totalAmount) {
        JsonObject source = new JsonObject()
                .put("id", 100L)
                .put("itemCode", "ITEM-10");
        if (unitCost != null) source.put("unitCost", new BigDecimal(unitCost));
        if (finalUnitCost != null) source.put("finalUnitCost", new BigDecimal(finalUnitCost));
        if (quantity != null) source.put("quantity", new BigDecimal(quantity));
        if (totalAmount != null) source.put("totalAmount", new BigDecimal(totalAmount));
        return source;
    }
}
