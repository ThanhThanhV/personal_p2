package com.xdp.inv.handler.transaction;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AbstractBusinessHandlerUnitValidationTest {

    @Test
    void shouldNormalizeUnitBeforeProcessingRecord() {
        TestBusinessHandler handler = new TestBusinessHandler();
        InvTransactionDTO row = validRow("  kg  ");

        Map<Long, List<InfoMessageDTO>> errors = process(handler, row, false);

        assertThat(errors).isEmpty();
        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(handler.processed).isTrue();
    }

    @Test
    void emptyInfoMessagesMeansValidProcessing() {
        TestBusinessHandler handler = new TestBusinessHandler();
        InvTransactionDTO row = validRow("EA");

        Map<Long, List<InfoMessageDTO>> messages = process(handler, row, true);

        assertThat(messages).isEmpty();
        assertThat(handler.processed).isTrue();
    }

    @Test
    void nullInfoMessageCollectorIsAnInvalidInternalContract() {
        TestBusinessHandler handler = new TestBusinessHandler();
        InvHeader header = new InvHeader();
        header.setTransaction("GR");
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .showError(true)
                .transactions(List.of(validRow("EA")))
                .build();

        assertThatThrownBy(() -> handler.processBusiness(
                null, header, request, new RefTransactionResponse(), null))
                .isInstanceOf(BusinessException.class);
        assertThat(handler.processed).isFalse();
    }

    @Test
    void shouldAddRowMessageAndSkipInvalidRecord() {
        TestBusinessHandler handler = new TestBusinessHandler();
        InvTransactionDTO row = validRow("A B");

        Map<Long, List<InfoMessageDTO>> errors = process(handler, row, true);

        assertThat(errors.get(10L)).singleElement()
                .satisfies(error -> {
                    assertThat(error.getField()).isEqualTo("unit");
                    assertThat(error.getMessage()).isNotBlank();
                });
        assertThat(handler.processed).isFalse();
    }

    @Test
    void shouldTreatWhitespaceOnlyUnitAsRowError() {
        TestBusinessHandler handler = new TestBusinessHandler();
        InvTransactionDTO row = validRow("   ");

        Map<Long, List<InfoMessageDTO>> errors = process(handler, row, true);

        assertThat(errors.get(10L)).singleElement()
                .satisfies(error -> assertThat(error.getField()).isEqualTo("unit"));
        assertThat(handler.processed).isFalse();
    }

    @Test
    void shouldThrowForInvalidUnitWhenRowMessagesAreDisabled() {
        TestBusinessHandler handler = new TestBusinessHandler();
        InvTransactionDTO row = validRow("H\u1ED8P");

        assertThatThrownBy(() -> process(handler, row, false))
                .isInstanceOf(BusinessException.class);
        assertThat(handler.processed).isFalse();
    }

    @Test
    void shouldStoreBaseUnitAndBaseQuantityTogether() {
        TestBusinessHandler handler = new TestBusinessHandler();
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        ReflectionTestUtils.setField(handler, "mdItemExchangeService", mdItemExchangeService);
        InvTransactionDTO row = validRow("BOX");
        ItemDTO item = ItemDTO.builder().id(20L).code("ITEM01").unit("EA").build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setItemDTOMap(Map.of("ITEM01", item));
        when(mdItemExchangeService.convertQuantity(
                20L, "BOX", "EA", BigDecimal.ONE, item))
                .thenReturn(new BigDecimal("10"));

        InvHeader header = new InvHeader();
        header.setTransaction("GR");
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .transactions(List.of(row))
                .build();
        handler.processBusiness(null, header, request, response, new HashMap<>());

        assertThat(row.getUnitBase()).isEqualTo("EA");
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("10");
        assertThat(handler.processed).isTrue();
    }

    @Test
    void shouldUseItemBaseUnitWhenDirectTransactionOmitsUnit() {
        TestBusinessHandler handler = new TestBusinessHandler();
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        ReflectionTestUtils.setField(handler, "mdItemExchangeService", mdItemExchangeService);
        InvTransactionDTO row = validRow(null);
        ItemDTO item = ItemDTO.builder().id(20L).code("ITEM01").unit(" ea ").build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setItemDTOMap(Map.of("ITEM01", item));
        when(mdItemExchangeService.convertQuantity(
                20L, "EA", "EA", BigDecimal.ONE, item))
                .thenReturn(BigDecimal.ONE);

        InvHeader header = new InvHeader();
        header.setTransaction("GR");
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .transactions(List.of(row))
                .build();
        handler.processBusiness(null, header, request, response, new HashMap<>());

        assertThat(row.getUnit()).isEqualTo("EA");
        assertThat(row.getUnitBase()).isEqualTo("EA");
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("1");
        assertThat(handler.processed).isTrue();
    }

    @Test
    void inactiveItemStopsBeforeConversionInBothValidationModesIncludingZeroQuantity() {
        for (boolean showError : List.of(true, false)) {
            TestBusinessHandler handler = new TestBusinessHandler();
            MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
            ReflectionTestUtils.setField(handler, "mdItemExchangeService", mdItemExchangeService);
            InvTransactionDTO row = validRow("EA");
            row.setQuantity(BigDecimal.ZERO);
            RefTransactionResponse refs = new RefTransactionResponse();
            refs.setItemDTOMap(Map.of("ITEM01", ItemDTO.builder()
                    .id(20L).code("ITEM01").unit("EA").status(0).build()));
            InvHeader header = InvHeader.builder().transaction("ADJ-IN").build();
            TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                    .showError(showError).transactions(List.of(row)).build();
            Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();
            if (showError) {
                handler.processBusiness(null, header, request, refs, errors);
                assertThat(errors.get(10L)).singleElement()
                        .satisfies(error -> assertThat(error.getField()).isEqualTo("item"));
            } else {
                assertThatThrownBy(() -> handler.processBusiness(null, header, request, refs, errors))
                        .isInstanceOfSatisfying(BusinessException.class,
                                error -> assertThat(error.getCode()).isEqualTo("6403"));
            }
            assertThat(handler.processed).isFalse();
            org.mockito.Mockito.verifyNoInteractions(mdItemExchangeService);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"true,service", "false,service", "true,asset", "false,asset"})
    void serviceAndAssetBlockDirectSaveBeforeConversionEvenWithZeroQuantity(boolean showError, String type) {
        TestBusinessHandler handler = new TestBusinessHandler();
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        ReflectionTestUtils.setField(handler, "mdItemExchangeService", mdItemExchangeService);
        InvTransactionDTO row = validRow("EA");
        row.setQuantity(BigDecimal.ZERO);
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.setItemDTOMap(Map.of("ITEM01", ItemDTO.builder().id(20L).code("ITEM01")
                .unit("EA").status(1).itemType(type).build()));
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .showError(showError).transactions(List.of(row)).build();
        Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();
        Runnable save = () -> handler.processBusiness(null, InvHeader.builder().transaction("ADJ-IN").build(),
                request, refs, errors);
        if (showError) {
            save.run();
            assertThat(errors.get(10L)).singleElement().satisfies(error ->
                    assertThat(error.getField()).isEqualTo("item"));
        } else {
            assertThatThrownBy(save::run).isInstanceOfSatisfying(BusinessException.class, error ->
                    assertThat(error.getCode()).isEqualTo("6413"));
        }
        assertThat(handler.processed).isFalse();
        org.mockito.Mockito.verifyNoInteractions(mdItemExchangeService);
    }

    private Map<Long, List<InfoMessageDTO>> process(
            TestBusinessHandler handler,
            InvTransactionDTO row,
            boolean showError
    ) {
        InvHeader header = new InvHeader();
        header.setTransaction("GR");

        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .showError(showError)
                .transactions(List.of(row))
                .build();
        Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();

        handler.processBusiness(null, header, request, new RefTransactionResponse(), errors);
        return errors;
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

    private static class TestBusinessHandler extends AbstractBusinessHandler<InvTransactionDTO> {
        private boolean processed;

        @Override
        protected void processRecord(
                RequestContext context,
                InvHeader header,
                InvTransactionDTO record,
                RefTransactionResponse refResponse,
                boolean showError,
                Map<Long, List<InfoMessageDTO>> infoMessages
        ) {
            processed = true;
        }
    }
}
