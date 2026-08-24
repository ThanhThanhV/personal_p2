package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AbstractImportHandlerUnitValidationTest {

    @Test
    void shouldNormalizeUnitBeforeCheckingItemUnits() {
        ExposedImportHandler handler = new ExposedImportHandler();
        InvTransactionDTO row = validRow(" kg ");
        ImportErrors errors = new ImportErrors();

        handler.validate(row, references(), errors);

        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getItemId()).isEqualTo(100L);
        assertThat(row.getPricingMethod()).isEqualTo("FIFO");
        assertThat(unitErrors(errors, row.getCheckId())).isEmpty();
    }

    @Test
    void shouldAddUnitRowMessageAndStopForInvalidFormat() {
        ExposedImportHandler handler = new ExposedImportHandler();
        InvTransactionDTO row = validRow("A B");
        ImportErrors errors = new ImportErrors();

        handler.validate(row, references(), errors);

        assertThat(unitErrors(errors, row.getCheckId())).singleElement()
                .satisfies(error -> assertThat(error.getMessage()).isNotBlank());
    }

    private List<InfoMessageDTO> unitErrors(ImportErrors errors, Long checkId) {
        return errors.getTransactions().getOrDefault(checkId, List.of()).stream()
                .filter(error -> "unit".equals(error.getField()))
                .toList();
    }

    private InvTransactionDTO validRow(String unit) {
        return InvTransactionDTO.builder()
                .id(1L)
                .checkId(10L)
                .itemCode("ITEM01")
                .unit(unit)
                .quantity(BigDecimal.ONE)
                .build();
    }

    private RefTransactionResponse references() {
        ItemDTO item = ItemDTO.builder()
                .id(100L)
                .code("ITEM01")
                .unit("KG")
                .pricingMethod("FIFO")
                .stock(true)
                .build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setItemDTOMap(Map.of(item.getCode(), item));
        return response;
    }

    private static class ExposedImportHandler extends AbstractImportHandler {
        @Override
        public ApplicationConstants.TransactionType getType() {
            return ApplicationConstants.TransactionType.GI;
        }

        @Override
        protected void saveBatchOtherAll(
                Connection connection,
                RequestContext context,
                RefTransactionResponse response
        ) {
            // Khong luu du lieu trong unit test validate.
        }

        void validate(
                InvTransactionDTO row,
                RefTransactionResponse references,
                ImportErrors errors
        ) {
            InvHeaderDTO header = new InvHeaderDTO();
            header.setTransaction(ApplicationConstants.TransactionType.GI.getValue());
            validateImportRecord(header, row, references, errors);
        }
    }
}
