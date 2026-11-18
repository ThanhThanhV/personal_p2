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
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.StockLimitCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    private final StockLimitService service = new StockLimitService(repo, catalog, config, mock(InvHeaderRepo.class));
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
    }

    @AfterEach
    void closeMessages() { messages.close(); }

    @ParameterizedTest
    @CsvSource({"89,false", "90,true", "91,true"})
    void minimumBoundary(String quantity, boolean blocked) {
        StockLimitResult result = service.check(context, List.of(line(2L, quantity)), Limit.MIN);
        assertThat(result.isBlocked()).isEqualTo(blocked);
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
    @CsvSource({"99,false", "100,true", "101,true"})
    void maximumUsesCurrentStock(String onHand, boolean blocked) {
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(1L, onHand)));
        StockLimitResult result = service.check(context, List.of(line(2L, "50")), Limit.MAX);
        assertThat(result.isBlocked()).isEqualTo(blocked);
    }

    @Test
    void sumsMultipleLinesBeforeComparingMinimum() {
        StockLimitResult result = service.check(context, List.of(line(2L, "45"), line(3L, "46")), Limit.MIN);
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.getViolations()).singleElement()
                .satisfies(violation -> assertThat(violation.quantity()).isEqualByComparingTo("91"));
        verify(repo).stock(context, Set.of("A"), Set.of("S"), Set.of("W"));
        verify(catalog).items(context, Set.of("A"));
    }

    @Test
    void convertsStockAndDemandToBaseUnit() {
        item.setExchanges(List.of(ItemExchangeDTO.builder().fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN).build()));
        BaseTransactionDTO stock = line(1L, "10"); stock.setUnit("BOX");
        BaseTransactionDTO demand = line(2L, "9"); demand.setUnit("BOX");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(stock));
        assertThat(service.check(context, List.of(demand), Limit.MIN).isBlocked()).isTrue();
    }

    @Test
    void doesNotBorrowStockFromAnotherWarehouse() {
        BaseTransactionDTO other = line(1L, "1000"); other.setWarehouseCode("OTHER");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(other));
        assertThat(service.check(context, List.of(line(2L, "1")), Limit.MIN).isBlocked()).isTrue();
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
        assertThat(service.check(context, List.of(line(2L, "100")), Limit.MIN).isBlocked()).isTrue();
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
    void locationTransferWithinSameWarehouseDoesNotReduceWarehouseTotal() {
        InvTransactionDTO transfer = transfer(2L, "95", "W");
        assertThat(service.check(context, List.of(transfer), Limit.MIN).getViolations()).isEmpty();
    }

    @Test
    void transferV2CannotBypassMinAtSave() {
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        service.prepareSave(context, header, refs, Set.of(2L), Set.of());
        assertThat(refs.getStockLimitCheck()).isNotNull();
        assertThatThrownBy(() -> refs.getStockLimitCheck().minimum(transfer(2L, "95", "W2"), item,
                new BigDecimal("95"))).isInstanceOf(BusinessException.class);
        verify(repo).documentLines(context, 5L, true);
        verifyNoInteractions(catalog);
    }

    @Test
    void transferV2ChecksPersistedSourceOnSubmission() {
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        when(repo.documentLines(context, 5L, true)).thenReturn(List.of(transfer(1L, "95", "W2")));
        assertThatThrownBy(() -> service.validateDocument(context, header)).isInstanceOf(BusinessException.class);
    }

    @Test
    void transferV2EditReplacesDocumentLineRatherThanAddingLotDemandTwice() {
        InvHeader header = InvHeader.builder().id(5L).transaction("TRANSFER").build();
        when(repo.documentLines(context, 5L, true)).thenReturn(List.of(transfer(1L, "80", "W2")));
        StockLimitResult result = service.document(context, header, List.of(transfer(1L, "89", "W2")), Set.of());
        assertThat(result.isBlocked()).isFalse();
        assertThat(service.document(context, header, List.of(transfer(1L, "90", "W2")), Set.of())
                .isBlocked()).isTrue();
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

    private InvTransactionDTO transfer(Long id, String quantity, String destination) {
        return InvTransactionDTO.builder().id(id).checkId(id).itemCode("A").siteCode("S")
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
    void unrelatedWarehouseWithMissingConversionDoesNotAffectRequestedBucket() {
        BaseTransactionDTO unrelated = line(1L, "5");
        unrelated.setWarehouseCode("OTHER"); unrelated.setUnit("UNKNOWN");
        when(repo.stock(eq(context), any(), any(), any())).thenReturn(List.of(line(2L, "100"), unrelated));
        assertThat(service.check(context, List.of(line(3L, "1")), Limit.MIN).isBlocked()).isFalse();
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
    void checkSupportsLocationCodeWhenWarehouseCodeNull() {
        BaseTransactionDTO lineWithLocation = BaseTransactionDTO.builder().id(2L).checkId(2L)
                .itemCode("A").siteCode("S").locationCode("W").unit("EA").quantity(new BigDecimal("95")).build();
        StockLimitResult result = service.check(context, List.of(lineWithLocation), Limit.MIN);
        assertThat(result.isBlocked()).isTrue();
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

    private InvHeader header() { return InvHeader.builder().id(5L).transaction("GI").build(); }
    private BaseTransactionDTO line(Long id, String quantity) {
        return BaseTransactionDTO.builder().id(id).checkId(id).itemCode("A").siteCode("S")
                .warehouseCode("W").unit("EA").quantity(new BigDecimal(quantity)).build();
    }
}
