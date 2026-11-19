package com.xdp.inv.handler.transaction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockedStatic;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.service.StockLimitService;
import org.mockito.Mockito;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.Mockito.mock;

import static org.mockito.Mockito.mockStatic;

import static org.mockito.Mockito.when;

import static org.mockito.ArgumentMatchers.any;

class UnmanagedTransactionQuantityPolicyTest {
    private MockedStatic<StaticContextAccessor> stockBeans;

    @BeforeEach
    void configureStockLimitBoundary() {
        StockLimitService stock = mock(StockLimitService.class);
        when(stock.check(any(), any(), any())).thenReturn(new StockLimitResult(Mode.WARN, List.of()));
        stockBeans = mockStatic(StaticContextAccessor.class);
        stockBeans.when(() -> StaticContextAccessor.getBean(StockLimitService.class)).thenReturn(stock);
    }

    @AfterEach
    void closeStockLimitBoundary() {
        stockBeans.close();
    }

    @ParameterizedTest
    @CsvSource({"GI,GI-MATERIAL,0.042", "GI,GI,0.585", "GR,GR,10.710", "GR,GR-PROD,0.5",
            "GR,GR-MATERIAL,0.5", "ADJ-IN,ADJ-IN,0.5", "ADJ-OUT,ADJ-OUT,0.5", "TRANSFER,TRANSFER,0.5"})
    void manuallyCreatedBusinessRejectsFractionalBaseUnitBeforeProcessing(
            String transaction, String type, String quantity) {
        RecordingBusiness business = new RecordingBusiness();
        InvTransactionDTO row = row(quantity);
        assertThatThrownBy(() -> save(business, transaction, type, List.of(row), true, false))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("6522"));
        assertThat(business.processed).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT", "TRANSFER"})
    void rowValidationCollectsEveryInvalidQuantityWithoutProcessingAnyLine(String transaction) {
        RecordingBusiness business = new RecordingBusiness();
        InvTransactionDTO first = row("0.042");
        InvTransactionDTO second = row("2.935");
        second.setCheckId(2L);
        Map<Long, List<InfoMessageDTO>> errors = save(business, transaction, transaction,
                List.of(first, second), true, true);
        assertThat(errors).containsOnlyKeys(1L, 2L);
        errors.values().forEach(messages -> assertThat(messages).singleElement()
                .satisfies(message -> assertThat(message.getField()).isEqualTo("quantity")));
        assertThat(business.processed).isZero();
    }

    @ParameterizedTest
    @CsvSource({"GR,true,5.000", "GR,false,0.042", "GI,true,5.000", "GI,false,0.042",
            "ADJ-IN,true,5.000", "ADJ-IN,false,0.042", "ADJ-OUT,true,5.000", "ADJ-OUT,false,0.042",
            "TRANSFER,true,5.000", "TRANSFER,false,0.042"})
    void validQuantityKeepsExactBaseSnapshot(String transaction, boolean wholeOnly, String quantity) {
        RecordingBusiness business = new RecordingBusiness();
        InvTransactionDTO row = row(quantity);
        assertThat(save(business, transaction, transaction, List.of(row), wholeOnly, true)).isEmpty();
        assertThat(business.processed).isEqualTo(1);
        assertThat(row.getBaseQuantity()).isEqualByComparingTo(quantity);
        assertThat(row.getUnitBase()).isEqualTo("KG");
    }

    private static MdItemExchangeService mdItemExchangeService() {
        return new MdItemExchangeService(Mockito.mock(MdInventoryCatalog.class), new ScmProperties());
    }

    private static InvTransactionDTO row(String quantity) {
        return InvTransactionDTO.builder().checkId(1L).itemCode("MATERIAL").unit("KG")
                .quantity(new BigDecimal(quantity)).build();
    }

    private static Map<Long, List<InfoMessageDTO>> save(
            RecordingBusiness business, String transaction, String type, List<InvTransactionDTO> rows,
            boolean wholeOnly, boolean rowErrors) {
        ItemDTO item = ItemDTO.builder().id(10L).companyId(137L).code("MATERIAL").unit("KG")
                .serialRequired(false).exchanges(List.of(ItemExchangeDTO.builder()
                        .fromUnit("KG").toUnit("KG").rate(BigDecimal.ONE)
                        .wholeQuantityOnly(wholeOnly).status(1).build())).build();
        RefTransactionResponse references = new RefTransactionResponse();
        references.setItemDTOMap(Map.of("MATERIAL", item));
        BaseTransactionHandler<InvTransactionDTO> handler = new BaseTransactionHandler<>() {
            @Override
            public List<String> getTypes() {
                return List.of(type);
            }

            @Override
            protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
                return business;
            }

            @Override
            protected RefTransactionResponse loadReferences(RequestContext context, InvHeader header,
                    IdCollector collector, Set<Long> deleteIds) {
                return references;
            }

            @Override
            protected void completeStorageReferences(RequestContext context, IdCollector collector,
                    RefTransactionResponse response) {
                // Fixture này chỉ kiểm policy số lượng trên Item/exchanges đã nạp sẵn.
            }
        };
        handler.configureMdItemExchangeService(mdItemExchangeService());
        return handler.processSave(RequestContext.of(137L, "tester"),
                InvHeader.builder().transaction(transaction).transType(type).build(),
                TransactionRequest.<InvTransactionDTO>builder().transactions(rows).showError(rowErrors)
                        .postableAccountCodes(Set.of()).build());
    }

    private static class RecordingBusiness extends AbstractBusinessHandler<InvTransactionDTO> {
        private int processed;

        @Override
        protected void processRecord(RequestContext context, InvHeader header, InvTransactionDTO record,
                RefTransactionResponse references, boolean showError, Map<Long, List<InfoMessageDTO>> errors) {
            processed++;
        }
    }
}
