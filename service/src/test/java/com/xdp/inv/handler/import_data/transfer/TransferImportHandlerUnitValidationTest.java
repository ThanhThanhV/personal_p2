package com.xdp.inv.handler.import_data.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class TransferImportHandlerUnitValidationTest {

    @Test
    void shouldNormalizeSourceAndTargetUnits() {
        ExposedTransferImportHandler handler = new ExposedTransferImportHandler();
        LotTransactionDTO row = validRow(" kg ", " ea ");
        ImportErrors errors = new ImportErrors();

        handler.validate(row, errors);

        assertThat(errors.hasError()).isFalse();
        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getLotTransactionTransferDTO().getUnit()).isEqualTo("EA");
    }

    @Test
    void shouldAddMessageForInvalidSourceUnit() {
        ExposedTransferImportHandler handler = new ExposedTransferImportHandler();
        LotTransactionDTO row = validRow("A B", "EA");
        ImportErrors errors = new ImportErrors();

        handler.validate(row, errors);

        assertThat(errors.getTransactions().get(10L)).singleElement()
                .satisfies(error -> assertThat(error.getField()).isEqualTo("unit"));
    }

    @Test
    void shouldAddMessageForInvalidTargetUnit() {
        ExposedTransferImportHandler handler = new ExposedTransferImportHandler();
        LotTransactionDTO row = validRow("KG", "H\u1ED8P");
        ImportErrors errors = new ImportErrors();

        handler.validate(row, errors);

        assertThat(errors.getTransactions().get(10L)).singleElement()
                .satisfies(error -> assertThat(error.getField()).isEqualTo("toUnit"));
    }

    private LotTransactionDTO validRow(String unit, String targetUnit) {
        return LotTransactionDTO.builder()
                .id(1L)
                .checkId(10L)
                .itemCode("ITEM01")
                .lotCode("LOT01")
                .unit(unit)
                .quantity(BigDecimal.ONE)
                .lotTransactionTransferDTO(LotTransactionTransferDTO.builder()
                        .unit(targetUnit)
                        .build())
                .build();
    }

    private static class ExposedTransferImportHandler extends TransferImportHandler {
        void validate(LotTransactionDTO row, ImportErrors errors) {
            validateImportRecord(
                    new InvHeaderDTO(), row,
                    new RefTransactionResponse(), errors
            );
        }
    }
}
