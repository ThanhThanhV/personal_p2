package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.response.StockLimitInfoResponse;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.StockLimitResult.Limit;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.scm_inv.sdk.client.MdCatalogClient;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.StockLimitCustomRepo;
import com.xdp.inv.repository.custom.StockLimitCustomRepo.Balance;
import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockLimitServiceTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final StockLimitCustomRepo repo = mock(StockLimitCustomRepo.class);
    private final MdCatalogClient catalog = mock(MdCatalogClient.class);
    private final ConfigService config = mock(ConfigService.class);
    private final StockLimitHistoryCustomRepo history = mock(StockLimitHistoryCustomRepo.class);
    private final MdInventoryCatalog exchangeCatalog = mock(MdInventoryCatalog.class);
    private final ScmProperties properties = new ScmProperties();
    private final MdItemExchangeService exchanges = new MdItemExchangeService(exchangeCatalog, properties);
    private final StockLimitService service = new StockLimitService(repo, catalog, config, mock(InvHeaderRepo.class), history, exchanges);
    private ItemDTO item;
    private MockedStatic<MessageContext> messages;

    @BeforeEach
    void setup() {
        messages = mockStatic(MessageContext.class);
        messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                .thenAnswer(call -> call.getArgument(0));
        messages.when(() -> MessageContext.getMessage(anyString())).thenAnswer(call -> call.getArgument(0));
        item = ItemDTO.builder().id(1L).code("A").unit("EA").minOnHand(10).maxOnHand(100)
                .exchanges(List.of()).build();
        when(catalog.items(eq(context), any())).thenReturn(Map.of("A", item));
        when(config.stockLimitMode(context)).thenReturn(Mode.BLOCK);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, "100")));
        when(repo.documentLines(eq(context), any(), anyBoolean())).thenReturn(List.of());
        when(repo.stock(eq(context), any(), any(), any(), any())).thenAnswer(call ->
                repo.stock(context, call.getArgument(1), call.getArgument(2), call.getArgument(3)));
    }

    @AfterEach
    void closeMessages() { messages.close(); }

    @ParameterizedTest
    @CsvSource({"89,false", "90,false", "91,true"})
    void minimumBoundary(String quantity, boolean blocked) {
        StockLimitResult result = service.check(context, List.of(line(2L, quantity)), Limit.MIN);
        assertThat(result.isBlocked()).isEqualTo(blocked);
    }

    @Test
    void latestReservationsMakeTheThreeUnitExampleWarnAndMaximumStillUsesPhysicalStock() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        when(repo.stock(eq(context), any(), any(), any()))
                .thenReturn(List.of(new Balance("A", "EA", new BigDecimal("15"), BigDecimal.TEN, BigDecimal.ZERO)));
        StockLimitResult result = service.check(context, List.of(line(2L, "3")), Limit.MIN);
        assertThat(result.getViolations()).singleElement().satisfies(v -> {
            assertThat(v.onHand()).isEqualByComparingTo("15");
            assertThat(v.available()).isEqualByComparingTo("5");
            assertThat(v.allocated()).isEqualByComparingTo("10");
            assertThat(v.afterQuantity()).isEqualByComparingTo("2");
        });
        item.setMaxOnHand(16);
        assertThat(service.check(context, List.of(line(2L, "3")), Limit.MAX).getViolations())
                .singleElement().satisfies(v -> assertThat(v.afterQuantity()).isEqualByComparingTo("18"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "vi", "lo"})
    void reservationDetailsMatchBetweenPreviewAndSaveWithoutExposingOwnReservation(String language) {
        ResourceBundle bundle = ResourceBundle.getBundle("language.message", Locale.forLanguageTag(language));
        messages.when(() -> MessageContext.getMessage(eq("stock_limit.minimum"), any(Object[].class)))
                .thenAnswer(call -> MessageFormat.format(bundle.getString("stock_limit.minimum"),
                        (Object[]) call.getArgument(1)));
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(
                new Balance("A", "EA", new BigDecimal("15"), BigDecimal.TEN, new BigDecimal("2"))));
        StockLimitResult preview = service.document(context, header(), List.of(line(2L, "3")), Set.of());
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        service.prepareSave(context, header(), refs, Set.of(2L), Set.of());
        refs.getStockLimitCheck().minimum(line(2L, "3"), item, new BigDecimal("3"));
        assertThat(preview.getViolations()).isEqualTo(refs.getStockLimitCheck().result().getViolations());
        assertThat(preview.getViolations()).singleElement().satisfies(v -> {
            assertThat(v.allocated()).isEqualByComparingTo("10");
            assertThat(v.available()).isEqualByComparingTo("7");
            assertThat(v.afterQuantity()).isEqualByComparingTo("4");
            assertThat(v.message()).contains("vi".equals(language)
                    ? "Tổng số lượng đang giữ: 10" : "(allocated): 10").doesNotContain("{6}");
        });
        assertThat(new ObjectMapper().valueToTree(preview).at("/violations/0/allocated").decimalValue())
                .isEqualByComparingTo("10");
        assertThat(new ObjectMapper().valueToTree(preview).at("/violations/0").has("ownAllocated")).isFalse();
    }

    @Test
    void saveAndSubmitExcludeOnlyTheSameDocumentsReservation() {
        when(repo.stock(context, Set.of("A"), Set.of(), Set.of(), 5L))
                .thenReturn(List.of(new Balance("A", "EA", new BigDecimal("25"), BigDecimal.TEN, BigDecimal.TEN)));
        when(repo.documentLines(context, 5L, false)).thenReturn(List.of(line(2L, "10")));
        InvHeader header = header();
        service.validateDocument(context, header);
        assertThat(header.getStockLimit().getViolations()).isEmpty();
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        service.prepareSave(context, header, refs, Set.of(2L), Set.of());
        assertThatCode(() -> refs.getStockLimitCheck().minimum(line(2L, "10"), item, BigDecimal.TEN))
                .doesNotThrowAnyException();
        assertThat(refs.getStockLimitCheck().result().getObservations()).singleElement()
                .satisfies(row -> assertThat(row.afterQuantity()).isEqualByComparingTo("15"));
    }

    @Test
    void repeatedChecksReadNewReservationsRatherThanEarlierResult() {
        when(repo.stock(eq(context), any(), any(), any()))
                .thenReturn(List.of(new Balance("A", "EA", new BigDecimal("15"), BigDecimal.ZERO, BigDecimal.ZERO)),
                        List.of(new Balance("A", "EA", new BigDecimal("15"), BigDecimal.TEN, BigDecimal.ZERO)));
        assertThat(service.check(context, List.of(line(2L, "3")), Limit.MIN).isBlocked()).isFalse();
        assertThat(service.check(context, List.of(line(2L, "3")), Limit.MIN).isBlocked()).isTrue();
    }

    @Test
    void importAndSaveUseTheSameAvailableRuleAndConvertHeldStock() {
        item.setExchanges(List.of(ItemExchangeDTO.builder().status(1).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN).build()));
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(
                new Balance("A", "BOX", new BigDecimal("2"), BigDecimal.ONE, BigDecimal.ZERO)));
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        StockLimitService.Check check = service.prepare(context, refs);
        assertThatThrownBy(() -> check.minimum(line(2L, "3"), item, new BigDecimal("3")))
                .isInstanceOf(BusinessException.class);
        assertThat(check.result().getViolations()).singleElement().satisfies(v -> {
            assertThat(v.onHand()).isEqualByComparingTo("20");
            assertThat(v.available()).isEqualByComparingTo("10");
            assertThat(v.allocated()).isEqualByComparingTo("10");
            assertThat(v.afterQuantity()).isEqualByComparingTo("7");
        });
    }

    @Test
    void warningAllowsSaveAndKeepsDetails() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        StockLimitResult result = service.check(context, List.of(line(2L, "95")), Limit.MIN);
        assertThat(result.isBlocked()).isFalse();
        assertThat(result.getViolations()).singleElement().satisfies(violation -> {
            assertThat(violation.checkId()).isEqualTo(2L);
            assertThat(violation.severity()).isEqualTo("WARN");
            assertThat(violation.afterQuantity()).isEqualByComparingTo("5");
            assertThat(violation.threshold()).isEqualByComparingTo("10");
        });
        assertThatCode(result::requireAllowed).doesNotThrowAnyException();
    }

    @Test
    void blockModeMarksViolationAsBlockAndPreventsSave() {
        when(config.stockLimitMode(context)).thenReturn(Mode.BLOCK);
        StockLimitResult result = service.check(context, List.of(line(2L, "95")), Limit.MIN);
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.getViolations()).singleElement().satisfies(violation -> {
            assertThat(violation.checkId()).isEqualTo(2L);
            assertThat(violation.severity()).isEqualTo("BLOCK");
        });
        assertThatThrownBy(result::requireAllowed).isInstanceOf(BusinessException.class);
    }

    @Test
    void blockCannotBeBypassedBySkippingPreview() {
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getInvTransactionDTOMap().put(2L, InvTransactionDTO.builder()
                .id(2L).itemCode("A").siteCode("S").warehouseCode("W").unit("EA")
                .quantity(new BigDecimal("95")).build());
        refs.getItemDTOMap().put("A", item);
        InvHeader header = header();
        service.prepareSave(context, header, refs, Set.of(2L), Set.of());
        assertThatThrownBy(() -> refs.getStockLimitCheck().minimum(
                refs.getInvTransactionDTOMap().get(2L), item, new BigDecimal("95")))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @CsvSource({"49,false", "50,false", "51,true"})
    void maximumUsesProjectedStock(String onHand, boolean blocked) {
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, onHand)));
        StockLimitResult result = service.check(context, List.of(line(2L, "50")), Limit.MAX);
        assertThat(result.isBlocked()).isEqualTo(blocked);
    }

    @Test
    void maximumReadsLatestStockAgainAfterOtherReceiptsOrIssues() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(
                List.of(line(1L, "50")), List.of(line(1L, "80")), List.of(line(1L, "20")));
        List<BaseTransactionDTO> receipt = List.of(line(2L, "30"));
        assertThat(service.check(context, receipt, Limit.MAX).getViolations()).isEmpty();
        assertThat(service.check(context, receipt, Limit.MAX).getViolations()).singleElement().satisfies(v -> {
            assertThat(v.onHand()).isEqualByComparingTo("80");
            assertThat(v.afterQuantity()).isEqualByComparingTo("110");
        });
        assertThat(service.check(context, receipt, Limit.MAX).getViolations()).isEmpty();
    }

    @Test
    void sumsMultipleLinesBeforeComparingMinimum() {
        StockLimitResult result = service.check(context, List.of(line(2L, "45"), line(3L, "46")), Limit.MIN);
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.getViolations()).singleElement()
                .satisfies(violation -> assertThat(violation.quantity()).isEqualByComparingTo("91"));
        verify(repo).stock(context, Set.of("A"), Set.of(), Set.of());
        verify(catalog).items(context, Set.of("A"));
    }

    @Test
    void convertsStockAndDemandToBaseUnit() {
        item.setExchanges(List.of(ItemExchangeDTO.builder().status(1).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN).build()));
        BaseTransactionDTO stock = line(1L, "10"); stock.setUnit("BOX");
        BaseTransactionDTO demand = line(2L, "9"); demand.setUnit("BOX");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(stock));
        assertThat(service.check(context, List.of(demand), Limit.MIN).isBlocked()).isFalse();
    }

    @Test
    void aggregatesStockAcrossWarehouses() {
        BaseTransactionDTO other = line(1L, "1000"); other.setWarehouseCode("OTHER");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(other));
        assertThat(service.check(context, List.of(line(2L, "1")), Limit.MIN).isBlocked()).isFalse();
    }

    @Test
    void missingThresholdDoesNotApply() {
        item.setMinOnHand(null);
        assertThat(service.check(context, List.of(line(2L, "95")), Limit.MIN).getViolations()).isEmpty();
    }

    @Test
    void nullMaxOnHandSkipsCheck() {
        item.setMaxOnHand(null);
        assertThat(service.check(context, List.of(line(2L, "500")), Limit.MAX).getViolations()).isEmpty();
    }

    @Test
    void nullThresholdInPrepareSaveSkipsCheck() {
        item.setMinOnHand(null);
        item.setMaxOnHand(null);
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getInvTransactionDTOMap().put(2L, InvTransactionDTO.builder()
                .id(2L).itemCode("A").siteCode("S").warehouseCode("W").unit("EA")
                .quantity(new BigDecimal("95")).build());
        refs.getItemDTOMap().put("A", item);
        InvHeader header = header();
        service.prepareSave(context, header, refs, Set.of(2L), Set.of());

        refs.getStockLimitCheck().minimum(refs.getInvTransactionDTOMap().get(2L), item, new BigDecimal("95"));
        refs.getStockLimitCheck().maximum(refs.getInvTransactionDTOMap().get(2L), item, new BigDecimal("95"));
        assertThat(refs.getStockLimitCheck().result().getViolations()).isEmpty();
        assertThatCode(() -> refs.getStockLimitCheck().result().requireAllowed()).doesNotThrowAnyException();
    }

    @Test
    void zeroThresholdIsAnExplicitThreshold() {
        item.setMinOnHand(0);
        assertThat(service.check(context, List.of(line(2L, "101")), Limit.MIN).isBlocked()).isTrue();
    }

    @Test
    void editKeepsUnchangedLinesAndReplacesOldQuantity() {
        when(repo.documentLines(context, 5L, false)).thenReturn(List.of(line(1L, "60"), line(2L, "30")));
        StockLimitResult result = service.document(context, header(), List.of(line(1L, "61")), Set.of());
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.getViolations().getFirst().quantity()).isEqualByComparingTo("91");
    }

    @Test
    void deletingLineRemovesItsDemand() {
        when(repo.documentLines(context, 5L, false)).thenReturn(List.of(line(1L, "60"), line(2L, "31")));
        assertThat(service.document(context, header(), List.of(), Set.of(2L)).isBlocked()).isFalse();
    }

    @Test
    void missingMasterOnDeletedLineDoesNotPreventRemovingItFromDraft() {
        BaseTransactionDTO missing = line(2L, "31");
        missing.setItemCode(null);
        when(repo.documentLines(context, 5L, false)).thenReturn(List.of(missing));
        assertThat(service.document(context, header(), List.of(), Set.of(2L)).getViolations()).isEmpty();
        assertThatThrownBy(() -> service.validateDocument(context, header()))
                .isInstanceOf(BusinessException.class).hasMessage("stock_limit.document_item_missing");
    }

    @Test
    void locationTransferWithinSameWarehouseDoesNotReduceWarehouseTotal() {
        InvTransactionDTO transfer = transfer(2L, "95", "W");
        assertThat(service.check(context, List.of(transfer), Limit.MIN).getViolations()).isEmpty();
    }

    @Test
    void transferV2DoesNotReduceCompanyTotalAtSave() {
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        service.prepareSave(context, header, refs, Set.of(2L), Set.of());
        assertThat(refs.getStockLimitCheck()).isNotNull();
        assertThatCode(() -> refs.getStockLimitCheck().minimum(transfer(2L, "95", "W2"), item,
                new BigDecimal("95"))).doesNotThrowAnyException();
        verify(repo).documentLines(context, 5L, true);
        verifyNoInteractions(catalog);
    }

    @Test
    void transferV2DoesNotReduceCompanyTotalOnSubmission() {
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        when(repo.documentLines(context, 5L, true)).thenReturn(List.of(transfer(1L, "95", "W2")));
        assertThatCode(() -> service.validateDocument(context, header)).doesNotThrowAnyException();
    }

    @Test
    void transferV2EditReplacesDocumentLineRatherThanAddingLotDemandTwice() {
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        when(repo.documentLines(context, 5L, true)).thenReturn(List.of(transfer(1L, "80", "W2")));
        StockLimitResult result = service.document(context, header, List.of(transfer(1L, "89", "W2")), Set.of());
        assertThat(result.isBlocked()).isFalse();
        assertThat(service.document(context, header, List.of(transfer(1L, "90", "W2")), Set.of())
                .isBlocked()).isFalse();
    }

    @Test
    void transferV2DeleteRemovesSourceDemand() {
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        when(repo.documentLines(context, 5L, true)).thenReturn(List.of(transfer(1L, "95", "W2")));
        assertThat(service.document(context, header, List.of(), Set.of(1L)).getViolations()).isEmpty();
    }

    @Test
    void deprecatedTrnIsNotAValidationEntryPoint() {
        assertThat(StockLimitService.applies(InvHeader.builder().transaction("TRN").build())).isFalse();
    }

    @Test
    void missingItemCannotProduceSuccessfulMinOrMaxPreflight() {
        when(catalog.items(eq(context), any())).thenReturn(Map.of());
        assertThatThrownBy(() -> service.check(context, List.of(line(2L, "1")), Limit.MIN))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.check(context, List.of(line(2L, "1")), Limit.MAX))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @CsvSource({"site,stock_limit.site_missing", "warehouse,stock_limit.warehouse_missing",
            "quantity,stock_limit.quantity_invalid", "item,stock_limit.item_unavailable"})
    void invalidSourceExplainsTheFieldAndItemInVietnamese(String field, String messageKey) {
        ResourceBundle bundle = ResourceBundle.getBundle("language.message", Locale.forLanguageTag("vi"));
        messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                .thenAnswer(call -> MessageFormat.format(bundle.getString(call.getArgument(0)),
                        call.getArgument(1, Object[].class)));
        BaseTransactionDTO demand = line(2L, "1");
        switch (field) {
            case "site" -> demand.setSiteCode(null);
            case "warehouse" -> demand.setWarehouseCode(null);
            case "quantity" -> demand.setQuantity(BigDecimal.ZERO);
            case "item" -> when(catalog.items(eq(context), any())).thenReturn(Map.of());
            default -> throw new IllegalArgumentException(field);
        }
        String expected = MessageFormat.format(bundle.getString(messageKey), "A");
        assertThatThrownBy(() -> service.check(context, List.of(demand), Limit.MAX))
                .isInstanceOf(BusinessException.class).hasMessage(expected);
    }

    private InvTransactionDTO transfer(Long id, String quantity, String destination) {
        return InvTransactionDTO.builder().transaction("TRANSFER").id(id).checkId(id).itemCode("A").siteCode("S")
                .warehouseCode("W").toSiteCode("S").toWarehouseCode(destination)
                .unit("EA").quantity(new BigDecimal(quantity)).build();
    }

    @Test
    void adjustmentIsOutOfScope() {
        InvHeader header = header(); header.setTransaction("ADJ");
        service.prepareSave(context, header, new RefTransactionResponse(), Set.of(), Set.of());
        verifyNoInteractions(catalog, repo);
    }

    @Test
    void missingConversionFailsInsteadOfAssumingZeroDemand() {
        BaseTransactionDTO demand = line(2L, "1"); demand.setUnit("BOX");
        assertThatThrownBy(() -> service.check(context, List.of(demand), Limit.MIN))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void allWarehousesRequireValidConversionForCompanyTotal() {
        BaseTransactionDTO unrelated = line(1L, "5");
        unrelated.setWarehouseCode("OTHER"); unrelated.setUnit("UNKNOWN");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(2L, "100"), unrelated));
        assertThatThrownBy(() -> service.check(context, List.of(line(3L, "1")), Limit.MIN))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void itemWithoutThresholdDoesNotRequireStockLookup() {
        item.setMinOnHand(null);
        service.check(context, List.of(line(2L, "95")), Limit.MIN);
        verify(repo, never()).stock(any(), any(), any(), any());
    }

    @Test
    void negativeDemandCannotBypassMinimum() {
        assertThatThrownBy(() -> service.check(context, List.of(line(2L, "-95")), Limit.MIN))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void lineSaveWarningDoesNotBecomeAnErrorAndRemainsInJson() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        StockLimitResult warning = service.check(context, List.of(line(2L, "95")), Limit.MIN);
        InfoResponse response = new StockLimitInfoResponse(warning);
        assertThat(new ObjectMapper().valueToTree(response).path("stockLimit").path("violations").size()).isEqualTo(1);
        assertThat(response.isError()).isFalse();
        assertThat(response.getInfoMessages()).isEmpty();
    }

    @Test
    void checkMaximumInCheckClassTriggersViolation() {
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        StockLimitService.Check check = service.prepare(context, refs);
        BaseTransactionDTO stock = line(1L, "105");
        check.addStock(stock, refs.getItemDTOMap());

        assertThatThrownBy(() -> check.maximum(line(2L, "10"), item, BigDecimal.TEN))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void checkMaximumInCheckClassAllowsWhenStockBelowMax() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of());
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        StockLimitService.Check check = service.prepare(context, refs);
        BaseTransactionDTO stock = line(1L, "80");
        check.addStock(stock, refs.getItemDTOMap());

        check.maximum(line(2L, "10"), item, BigDecimal.TEN);
        assertThat(check.result().getViolations()).isEmpty();
    }

    @Test
    void grDocumentPreviewChecksMaxLimit() {
        InvHeader grHeader = InvHeader.builder().id(10L).transaction("GR").build();
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, "120")));
        StockLimitResult result = service.document(context, grHeader, List.of(line(2L, "10")), Set.of(), Limit.MAX);
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.getViolations().getFirst().limit()).isEqualTo(Limit.MAX);
    }

    @Test
    void locationCannotReplaceWarehouseCode() {
        BaseTransactionDTO lineWithLocation = BaseTransactionDTO.builder().id(2L).checkId(2L)
                .itemCode("A").siteCode("S").locationCode("W").unit("EA").quantity(new BigDecimal("95")).build();
        assertThatThrownBy(() -> service.check(context, List.of(lineWithLocation), Limit.MIN))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void documentWithNullChangedDoesNotThrow() {
        InvHeader header = header();
        assertThatCode(() -> service.document(context, header, null, Set.of())).doesNotThrowAnyException();
    }

    @Test
    void snapshotWithNullSearchDoesNotThrow() {
        assertThatCode(() -> service.snapshot(context, null)).doesNotThrowAnyException();
    }

    @Test
    void validateDocumentThrowsWhenBlocked() {
        InvHeader header = header();
        when(repo.documentLines(eq(context), eq(5L), anyBoolean()))
                .thenReturn(List.of(line(1L, "95")));
        when(repo.stock(eq(context), any(), any(), any()))
                .thenReturn(List.of(line(1L, "100")));

        assertThatThrownBy(() -> service.validateDocument(context, header))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void validateDocumentAllowsWhenStockSafe() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        InvHeader header = header();
        when(repo.documentLines(eq(context), eq(5L), anyBoolean()))
                .thenReturn(List.of(line(1L, "50")));
        when(repo.stock(eq(context), any(), any(), any()))
                .thenReturn(List.of(line(1L, "100")));

        assertThatCode(() -> service.validateDocument(context, header)).doesNotThrowAnyException();
    }

    @Test
    void validateDocumentChecksMaxForGr() {
        InvHeader grHeader = InvHeader.builder().id(10L).transaction("GR").build();
        when(repo.documentLines(eq(context), eq(10L), anyBoolean()))
                .thenReturn(List.of(line(1L, "10")));
        when(repo.stock(eq(context), any(), any(), any()))
                .thenReturn(List.of(line(1L, "120")));

        assertThatThrownBy(() -> service.validateDocument(context, grHeader))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @CsvSource({"100,false", "150,true"})
    void companyTotalMatchesMultipleWarehouseExample(int minimum, boolean blocked) {
        item.setMinOnHand(minimum);
        BaseTransactionDTO stockA = line(1L, "150");
        BaseTransactionDTO stockX = line(2L, "200"); stockX.setWarehouseCode("X"); stockX.setSiteCode("S2");
        BaseTransactionDTO stockOther = line(3L, "50"); stockOther.setWarehouseCode("OTHER");
        BaseTransactionDTO issueX = line(5L, "200"); issueX.setWarehouseCode("X"); issueX.setSiteCode("S2");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(stockA, stockX, stockOther));
        StockLimitResult result = service.check(context, List.of(line(4L, "100"), issueX), Limit.MIN);
        assertThat(result.isBlocked()).isEqualTo(blocked);
        if (blocked) assertThat(result.getViolations()).singleElement().satisfies(v -> {
            assertThat(v.onHand()).isEqualByComparingTo("400");
            assertThat(v.quantity()).isEqualByComparingTo("300");
            assertThat(v.afterQuantity()).isEqualByComparingTo("100");
        });
    }

    @Test
    void inlineMaximumAccumulatesRowsAndPreservesWarningTotals() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, "50")));
        RefTransactionResponse refs = new RefTransactionResponse(); refs.getItemDTOMap().put("A", item);
        StockLimitService.Check check = service.prepare(context, refs);
        check.maximum(line(2L, "30"), item, new BigDecimal("30"));
        check.maximum(line(3L, "30"), item, new BigDecimal("30"));
        check.maximum(line(4L, "10"), item, BigDecimal.TEN);
        assertThat(check.result().isBlocked()).isFalse();
        assertThat(check.result().getViolations()).singleElement().satisfies(v -> {
            assertThat(v.quantity()).isEqualByComparingTo("70");
            assertThat(v.afterQuantity()).isEqualByComparingTo("120");
        });
    }

    @Test
    void eachCheckReadsCurrentThresholdStockAndMode() {
        item.setMinOnHand(100);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, "400")));
        assertThat(service.check(context, List.of(line(2L, "300")), Limit.MIN).isBlocked()).isFalse();
        item.setMinOnHand(150);
        assertThat(service.check(context, List.of(line(2L, "300")), Limit.MIN).isBlocked()).isTrue();
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        assertThat(service.check(context, List.of(line(2L, "300")), Limit.MIN).isBlocked()).isFalse();
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, "500")));
        assertThat(service.check(context, List.of(line(2L, "300")), Limit.MIN).getViolations()).isEmpty();
    }

    @Test
    void saveMaximumIncludesUnchangedReceiptRows() {
        when(config.stockLimitMode(context)).thenReturn(Mode.WARN);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, "50")));
        when(repo.documentLines(context, 5L, false)).thenReturn(List.of(line(2L, "30"), line(3L, "50")));
        RefTransactionResponse refs = new RefTransactionResponse(); refs.getItemDTOMap().put("A", item);
        InvHeader header = InvHeader.builder().id(5L).transaction("GR").build();
        service.prepareSave(context, header, refs, Set.of(3L), Set.of());
        refs.getStockLimitCheck().maximum(line(3L, "40"), item, new BigDecimal("40"));
        assertThat(header.getStockLimit().getViolations()).singleElement().satisfies(v -> {
            assertThat(v.quantity()).isEqualByComparingTo("70");
            assertThat(v.afterQuantity()).isEqualByComparingTo("120");
        });
    }

    @Test
    void previewDoesNotWriteHistoryAndSnapshotKeepsOldThreshold() {
        StockLimitResult result = service.check(context, List.of(line(2L, "89")), Limit.MIN);
        verifyNoInteractions(history);
        item.setMinOnHand(20);
        assertThat(result.getObservations()).singleElement().satisfies(row -> {
            assertThat(row.minOnHand()).isEqualTo(10);
            assertThat(row.maxOnHand()).isEqualTo(100);
            assertThat(row.violated()).isFalse();
            assertThat(row.afterQuantity()).isEqualByComparingTo("11");
        });
        InvHeader saved = header(); saved.setStockLimit(result);
        service.record(context, saved, StockLimitHistoryCustomRepo.SAVE);
        verify(history).append(context, List.of(5L), saved.getCode(), StockLimitHistoryCustomRepo.SAVE, result);
        assertThat(new ObjectMapper().valueToTree(result).has("observations")).isFalse();
        assertThat(new ObjectMapper().valueToTree(result).has("checkedAt")).isFalse();
    }

    @Test
    void minimumUsesTenantBidirectionalPolicyWithoutAnotherMdLookup() {
        properties.getItemExchange().setBidirectionalEnabled(true);
        properties.getItemExchange().setUseCompanies(Set.of(137L));
        item.setMinOnHand(5);
        item.setExchanges(List.of(ItemExchangeDTO.builder().status(1).fromUnit("EA").toUnit("BOX")
                .rate(new BigDecimal("0.1")).build()));
        BaseTransactionDTO stock = line(1L, "2"); stock.setUnit("BOX");
        BaseTransactionDTO demand = line(2L, "1"); demand.setUnit("BOX");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(stock));
        assertThat(service.check(context, List.of(demand), Limit.MIN).isBlocked()).isFalse();
        verifyNoInteractions(exchangeCatalog);
        properties.getItemExchange().setBidirectionalEnabled(false);
        assertThatThrownBy(() -> service.check(context, List.of(demand), Limit.MIN))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "WARN,MIN,15.0000000,10.0000000,3.0000000,15,10,5,2",
            "WARN,MIN,15.1234567,10.0000000,3.0000000,15.123,10,5.123,2.123",
            "WARN,MIN,15.1235000,10.0000000,3.0000000,15.124,10,5.124,2.124",
            "BLOCK,MIN,10.0000000,0.0000000,0.0004000,10,0,10,10",
            "WARN,MAX,350.0000000,0.0000000,1.0000000,350,0,350,351",
            "WARN,MAX,350.1200000,0.0000000,0.0034567,350.12,0,350.12,350.123",
            "WARN,MAX,350.1235000,0.0000000,0.0010000,350.124,0,350.124,350.125",
            "BLOCK,MAX,350.0000000,0.0000000,0.0004000,350,0,350,350"
    })
    void vietnameseMessagesFormatPreviewAndSaveWithoutRoundingValidation(Mode mode, Limit limit,
            String stock, String held, String quantity, String shownStock, String shownHeld,
            String shownAvailable, String shownAfter) {
        ResourceBundle bundle = ResourceBundle.getBundle("language.message", Locale.forLanguageTag("vi"));
        messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                .thenAnswer(call -> MessageFormat.format(bundle.getString(call.getArgument(0)),
                        call.getArgument(1, Object[].class)));
        when(config.stockLimitMode(context)).thenReturn(mode);
        item.setMaxOnHand(350);
        Balance balance = new Balance("A", "EA", new BigDecimal(stock), new BigDecimal(held), BigDecimal.ZERO);
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(balance));
        BaseTransactionDTO demand = line(2L, quantity);
        StockLimitResult preview = service.check(context, List.of(demand), limit);
        StockLimitService.Check check = new StockLimitService.Check(mode, context, exchanges);
        check.addStock(balance, Map.of("A", item));
        Runnable save = () -> {
            if (limit == Limit.MIN) check.minimum(demand, item, demand.getQuantity());
            else check.maximum(demand, item, demand.getQuantity());
        };
        if (mode == Mode.BLOCK) {
            assertThatThrownBy(save::run).isInstanceOf(BusinessException.class);
        } else {
            save.run();
        }
        assertThat(preview.isBlocked()).isEqualTo(mode == Mode.BLOCK);
        assertThat(check.result().getViolations()).isEqualTo(preview.getViolations());
        String expected = limit == Limit.MIN
                ? "Hàng hóa A: Tổng tồn sau xuất (" + shownAfter + ") thấp hơn số lượng tồn tối thiểu (10). "
                        + "Tồn hiện tại toàn bộ kho: " + shownStock
                        + ". Số lượng khả dụng sau khi trừ phần giữ của phiếu khác: " + shownAvailable
                        + ". Tổng số lượng đang giữ: " + shownHeld + "."
                : "Hàng hóa A: Tổng tồn sau nhập (" + shownAfter + ") vượt số lượng tồn tối đa (350). "
                        + "Tồn hiện tại toàn bộ kho: " + shownStock + ".";
        assertThat(preview.getViolations()).singleElement().satisfies(violation -> {
            assertThat(violation.message()).isEqualTo(expected).doesNotContain("Min", "Max");
            assertThat(violation.onHand()).isEqualByComparingTo(stock);
            BigDecimal exactAfter = limit == Limit.MIN
                    ? new BigDecimal(stock).subtract(new BigDecimal(held)).subtract(new BigDecimal(quantity))
                    : new BigDecimal(stock).add(new BigDecimal(quantity));
            assertThat(violation.afterQuantity()).isEqualByComparingTo(exactAfter);
        });
    }

    private InvHeader header() { return InvHeader.builder().id(5L).transaction("GI").build(); }
    private BaseTransactionDTO line(Long id, String quantity) {
        return BaseTransactionDTO.builder().id(id).checkId(id).itemCode("A").siteCode("S")
                .warehouseCode("W").unit("EA").quantity(new BigDecimal(quantity)).build();
    }
}
