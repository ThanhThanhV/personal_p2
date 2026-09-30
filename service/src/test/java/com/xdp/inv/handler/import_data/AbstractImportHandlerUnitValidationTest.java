package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.serial.orchestration.SerialFacade;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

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

    @Test
    void shouldUseItemBaseUnitWhenImportOmitsUnit() {
        ExposedImportHandler handler = new ExposedImportHandler();
        InvTransactionDTO row = validRow(null);
        ImportErrors errors = new ImportErrors();

        handler.validate(row, references(), errors);

        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getUnitBase()).isEqualTo("KG");
        assertThat(unitErrors(errors, row.getCheckId())).isEmpty();
    }

    @Test
    void importRoutesSerialLifecycleForReceiptIssueAndTransfer() {
        ExposedImportHandler handler = new ExposedImportHandler();
        SerialFacade facade = mock(SerialFacade.class);
        RequestContext context = RequestContext.of(1L, "test");
        InvHeaderDTO gr = InvHeaderDTO.builder().id(1L).transaction("GR").build();
        InvHeaderDTO gi = InvHeaderDTO.builder().id(2L).transaction("GI").build();
        InvHeaderDTO transfer = InvHeaderDTO.builder().id(3L).transaction("TRANSFER").build();
        when(facade.createForImport(context, gr)).thenReturn(
                com.xdp.inv.handler.import_data.dto.ImportResult.success(1));
        when(facade.createForImport(context, gi)).thenReturn(
                com.xdp.inv.handler.import_data.dto.ImportResult.success(1));
        when(facade.createForImport(context, transfer)).thenReturn(
                com.xdp.inv.handler.import_data.dto.ImportResult.success(1));

        handler.routeSerialDrafts(facade, context, List.of(gr, gi, transfer));

        verify(facade).createForImport(context, gr);
        verify(facade).createForImport(context, gi);
        verify(facade).createForImport(context, transfer);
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

        void routeSerialDrafts(
                SerialFacade facade,
                RequestContext context,
                List<InvHeaderDTO> headers
        ) {
            this.serialFacade = facade;
            createSerialDrafts(context, headers);
        }
    }
}
