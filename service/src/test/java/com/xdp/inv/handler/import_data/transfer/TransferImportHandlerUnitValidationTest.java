package com.xdp.inv.handler.import_data.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TransferImportHandlerUnitValidationTest {

    @Test
    void v2TransactionsSentToTrnHandlerAreRejectedBeforeHeaderPersistence() {
        AtomicBoolean persisted = new AtomicBoolean();
        WrongStructureHandler handler = new WrongStructureHandler(persisted);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(1L).checkId(1L)
                .transactions(List.of(InvTransactionDTO.builder()
                        .id(10L).itemCode("ITEM-1").build()))
                .build();

        ImportResult result = handler.importData(
                RequestContext.of(137L, "test"), List.of(header));

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrors().getHeaders().get(1L))
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("transactions"));
        assertThat(persisted).isFalse();
    }

    @Test
    void headerOnlyImportIsAllowedAndSkipsLotPersistence() {
        AtomicBoolean headerPersisted = new AtomicBoolean();
        HeaderOnlyHandler handler = new HeaderOnlyHandler(headerPersisted);
        Instant date = Instant.parse("2026-08-27T00:00:00Z");
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(1L).checkId(1L)
                .transCode("INV-21")
                .transDate(date).documentDate(date).currency("VND")
                .transactions(List.of()).lotTransactions(List.of())
                .build();

        ImportResult result = handler.importData(
                RequestContext.of(137L, "test"), List.of(header));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getSuccessCount()).isOne();
        assertThat(headerPersisted).isTrue();

        LotTransactionCustomRepo lotRepo = mock(LotTransactionCustomRepo.class);
        new EmptyDetailPersistenceHandler(lotRepo).persistEmptyDetails();
        verifyNoInteractions(lotRepo);
    }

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

    private static class WrongStructureHandler extends TransferImportHandler {
        private final AtomicBoolean persisted;

        WrongStructureHandler(AtomicBoolean persisted) {
            this.persisted = persisted;
        }

        @Override
        public RefTransactionResponse initData(
                RequestContext context,
                List<InvHeaderDTO> headers
        ) {
            return new RefTransactionResponse();
        }

        @Override
        protected void saveBatchAll(
                RequestContext context,
                List<InvHeaderDTO> headers,
                RefTransactionResponse response
        ) {
            persisted.set(true);
        }
    }

    private static class HeaderOnlyHandler extends TransferImportHandler {
        private final AtomicBoolean persisted;

        HeaderOnlyHandler(AtomicBoolean persisted) {
            this.persisted = persisted;
        }

        @Override
        public RefTransactionResponse initData(
                RequestContext context,
                List<InvHeaderDTO> headers
        ) {
            TransactionTypeDTO type = mock(TransactionTypeDTO.class);
            when(type.getType()).thenReturn("TRN");
            RefTransactionResponse response = new RefTransactionResponse();
            response.getTransactionTypeDTOMap().put("INV-21", type);
            response.getPeriodDTOMap().put("27-08-2026",
                    PeriodDTO.builder().code("202608").build());
            response.getCheckPeriodDTOMap().put("27-08-2026",
                    CheckPeriodDTO.builder().open(true).build());
            return response;
        }

        @Override
        public void initHeader(RequestContext context, InvHeaderDTO header) {
            header.setId(2L);
        }

        @Override
        protected void saveBatchAll(
                RequestContext context,
                List<InvHeaderDTO> headers,
                RefTransactionResponse response
        ) {
            persisted.set(true);
        }
    }

    private static class EmptyDetailPersistenceHandler extends TransferImportHandler {
        EmptyDetailPersistenceHandler(LotTransactionCustomRepo lotRepo) {
            this.lotTransactionCustomRepo = lotRepo;
        }

        void persistEmptyDetails() {
            savePrimaryRecords(
                    null,
                    RequestContext.of(137L, "test"),
                    new RefTransactionResponse()
            );
        }
    }
}
