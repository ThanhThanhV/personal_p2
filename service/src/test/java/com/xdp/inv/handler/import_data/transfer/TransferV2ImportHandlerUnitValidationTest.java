package com.xdp.inv.handler.import_data.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.transaction.transfer.TransferLotSourceResolver;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransferV2ImportHandlerUnitValidationTest {

    @Test
    void acceptsInvTransferMasterTypeButRoutesImportToTransferV2() {
        ExposedHandler handler = new ExposedHandler();

        assertThat(handler.supports("UNKNOWN")).isFalse();
        assertThat(handler.supports("TRANSFER")).isTrue();
        assertThat(handler.route("INV_TRN")).isEqualTo("TRANSFER");
    }

    @Test
    void nullTransactionDateRejectsHeaderAndNeverPersists() {
        AtomicBoolean persisted = new AtomicBoolean();
        HeaderValidationHandler handler = new HeaderValidationHandler(persisted);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(1L).checkId(1L)
                .transCode("TRANSFER-INTERNAL")
                .transDate(null)
                .documentDate(Instant.parse("2026-08-27T00:00:00Z"))
                .currency("VND")
                .transactions(List.of(InvTransactionDTO.builder()
                        .id(10L).checkId(10L).itemCode("ITEM-1").build()))
                .build();
        assertThat(header.getNullableTransDate()).isNull();

        ImportResult result = handler.importData(
                RequestContext.of(1L, "test"), List.of(header));

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrors().getHeaders().get(1L))
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("transDate"));
        assertThat(persisted).isFalse();
    }

    @Test
    void validHeaderWithoutTransactionsIsPersistedWithoutDetailValidation() {
        AtomicBoolean persisted = new AtomicBoolean();
        HeaderOnlyHandler handler = new HeaderOnlyHandler(persisted);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(1L).checkId(1L)
                .transCode("TRANSFER-INTERNAL")
                .transDate(Instant.parse("2026-08-27T00:00:00Z"))
                .documentDate(Instant.parse("2026-08-27T00:00:00Z"))
                .currency("VND")
                .transactions(List.of())
                .build();

        ImportResult result = handler.importData(
                RequestContext.of(1L, "test"), List.of(header));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(persisted).isTrue();
    }

    @Test
    void acceptsAndNormalizesAnActiveExchangeUnit() {
        ItemExchangeDTO exchange = ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12")).build();
        exchange.setStatus(1);
        InvTransactionDTO line = line(" box ");
        ImportErrors errors = new ImportErrors();

        new ExposedHandler().validate(line, references(exchange), errors);

        assertThat(errors.hasError()).isFalse();
        assertThat(line.getUnit()).isEqualTo("BOX");
        assertThat(line.getUnitBase()).isEqualTo("EA");
    }

    @Test
    void rejectsAnInactiveExchangeUnit() {
        ItemExchangeDTO exchange = ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12")).build();
        exchange.setStatus(0);
        InvTransactionDTO line = line("BOX");
        ImportErrors errors = new ImportErrors();

        new ExposedHandler().validate(line, references(exchange), errors);

        assertThat(errors.getTransactions().get(line.getCheckId()))
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("unit"));
    }

    private InvTransactionDTO line(String unit) {
        return InvTransactionDTO.builder()
                .id(10L)
                .checkId(10L)
                .itemCode("ITEM-1")
                .unit(unit)
                .quantity(BigDecimal.ONE)
                .siteCode("SITE-1")
                .warehouseCode("WH-SOURCE")
                .toWarehouseCode("WH-TARGET")
                .build();
    }

    private RefTransactionResponse references(ItemExchangeDTO exchange) {
        RefTransactionResponse response = new RefTransactionResponse();
        response.getItemDTOMap().put("ITEM-1", ItemDTO.builder()
                .id(100L).code("ITEM-1").stock(true).unit("EA")
                .exchanges(List.of(exchange)).build());
        response.getSiteDTOMap().put("SITE-1", SiteDTO.builder()
                .id(200L).code("SITE-1").isLocation(false).build());
        response.getWarehouseDTOMap().put("WH-SOURCE", WarehouseDTO.builder()
                .id(300L).code("WH-SOURCE").siteId(200L).siteCode("SITE-1").build());
        return response;
    }

    private static class ExposedHandler extends TransferV2ImportHandler {
        ExposedHandler() {
            super(null, mock(TransferLotSourceResolver.class));
        }

        void validate(
                InvTransactionDTO line,
                RefTransactionResponse response,
                ImportErrors errors
        ) {
            validateImportRecord(
                    InvHeaderDTO.builder().transaction("TRANSFER").build(),
                    line,
                    response,
                    errors
            );
        }

        boolean supports(String transactionType) {
            return supportsImportTransaction(transactionType);
        }

        String route(String transType) {
            return resolveImportTransaction(transType);
        }
    }

    private static class HeaderValidationHandler extends TransferV2ImportHandler {
        private final AtomicBoolean persisted;

        HeaderValidationHandler(AtomicBoolean persisted) {
            super(null, mock(TransferLotSourceResolver.class));
            this.persisted = persisted;
        }

        @Override
        public RefTransactionResponse initData(
                RequestContext context,
                List<InvHeaderDTO> headers
        ) {
            TransactionTypeDTO type = mock(TransactionTypeDTO.class);
            when(type.getType()).thenReturn("TRANSFER");
            RefTransactionResponse response = new RefTransactionResponse();
            response.getTransactionTypeDTOMap().put("TRANSFER-INTERNAL", type);
            return response;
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

    private static class HeaderOnlyHandler extends TransferV2ImportHandler {
        private final AtomicBoolean persisted;

        HeaderOnlyHandler(AtomicBoolean persisted) {
            super(null, mock(TransferLotSourceResolver.class));
            this.persisted = persisted;
            this.serialFacade = mock(com.xdp.inv.serial.orchestration.SerialFacade.class);
        }

        @Override
        public RefTransactionResponse initData(
                RequestContext context,
                List<InvHeaderDTO> headers
        ) {
            TransactionTypeDTO type = mock(TransactionTypeDTO.class);
            when(type.getType()).thenReturn("INV_TRN");
            RefTransactionResponse response = new RefTransactionResponse();
            response.getTransactionTypeDTOMap().put("TRANSFER-INTERNAL", type);
            response.getPeriodDTOMap().put("27-08-2026",
                    PeriodDTO.builder().code("202608").open(true).build());
            response.getCheckPeriodDTOMap().put("27-08-2026",
                    CheckPeriodDTO.builder().date("27-08-2026").open(true).build());
            return response;
        }

        @Override
        public void initHeader(RequestContext context, InvHeaderDTO header) {
            header.setId(100L);
            header.setTransaction("TRANSFER");
            header.setCompanyId(context.getCompanyId());
            header.setStatus(5);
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
}
