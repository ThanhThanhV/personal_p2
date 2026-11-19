package com.xdp.inv.handler.import_data;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.service.StockLimitService;
import com.xdp.lib.utils.StaticContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.mockito.MockedStatic;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class ImportItemStorageDuplicateTest {

    private static final Instant DATE = Instant.parse("2026-10-31T01:00:00Z");
    private static final RequestContext CONTEXT = RequestContext.of(137L, "import-duplicate-test");

    private MockedStatic<StaticContextAccessor> beans;

    @BeforeEach
    void configureStockLimitFixture() {
        StockLimitService stockLimits = mock(StockLimitService.class);
        when(stockLimits.prepare(any(), any())).thenAnswer(call -> new StockLimitService.Check(Mode.WARN, CONTEXT, mock(MdItemExchangeService.class)));
        beans = mockStatic(StaticContextAccessor.class);
        beans.when(() -> StaticContextAccessor.getBean(StockLimitService.class)).thenReturn(stockLimits);
    }

    @AfterEach
    void closeBeans() {
        beans.close();
    }

    @ParameterizedTest
    @CsvSource({",,false", ",0,false", "40,40,false", ",40,true", "40,41,true"})
    void returnsDuplicateAtOriginalRowAndNeverSavesTheInvalidBatch(String first, String second, boolean allowed) {
        TestImport handler = new TestImport();
        InvHeaderDTO header = header(1L, row(10L, first), row(11L, second));
        ImportResult result = handler.importData(CONTEXT, List.of(header));

        assertThat(result.isSuccess()).isEqualTo(allowed);
        assertThat(handler.saved).isEqualTo(allowed);
        assertThat(handler.processed).isEqualTo(allowed ? 2 : 1);
        if (!allowed) {
            assertThat(result.getErrors().getTransactions()).containsOnlyKeys(11L);
            assertThat(result.getErrors().getTransactions().get(11L)).singleElement().satisfies(error -> {
                assertThat(error.getField()).isEqualTo("item");
                assertThat(error.getMessage()).isNotBlank();
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"GI", "GI-MATERIAL", "ADJ-IN", "ADJ-OUT", "TRANSFER"})
    void distinctImportedHeadersShareBatchTimeAndKeepTheirOwnStockScope(String transactionType) {
        TestImport handler = new TestImport(TransactionType.fromValue(transactionType));
        InvHeaderDTO first = header(1L, row(10L, null));
        InvHeaderDTO second = header(2L, row(11L, null));
        Instant midnight = Instant.parse("2026-10-30T17:00:00Z");
        first.setTransDate(midnight);
        second.setTransDate(midnight);
        ImportResult result = handler.importData(CONTEXT,
                List.of(first, second));
        assertThat(result.isSuccess()).isTrue();
        assertThat(handler.saved).isTrue();
        assertThat(handler.processed).isEqualTo(2);
        Instant expected = midnight.plusSeconds(CONTEXT.getRequestTime().atZone(DateUtils.DEFAULT_ZONE_ID)
                .toLocalTime().toSecondOfDay());
        assertThat(first.getNullableTransDate()).isEqualTo(expected);
        assertThat(second.getNullableTransDate()).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-31T00:00:00+07:00", "2026-10-31T17:41:48+07:00", "2026-10-31T00:00:00Z"})
    void receiptImportsPreserveRequestedInstant(String timestamp) {
        TestImport handler = new TestImport();
        InvHeaderDTO header = header(1L, row(10L, null));
        Instant requested = Instant.parse(timestamp);
        header.setTransDate(requested);

        ImportResult result = handler.importData(CONTEXT, List.of(header));

        assertThat(result.isSuccess()).isTrue();
        assertThat(handler.saved).isTrue();
        assertThat(header.getNullableTransDate()).isEqualTo(requested);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GR-MATERIAL", "GR-PROD"})
    void receiptHandlerPreservesMidnightDespitePayloadType(String transactionType) {
        TestImport handler = new TestImport(TransactionType.fromValue(transactionType));
        InvHeaderDTO header = header(1L, row(10L, null));
        Instant requested = Instant.parse("2026-10-31T00:00:00+07:00");
        header.setTransDate(requested);
        header.setTransaction("GI");
        header.setTransType("GI-OTHER");

        ImportResult result = handler.importData(CONTEXT, List.of(header));

        assertThat(result.isSuccess()).isTrue();
        assertThat(handler.saved).isTrue();
        assertThat(header.getTransType()).isEqualTo(transactionType);
        assertThat(header.getNullableTransDate()).isEqualTo(requested);
    }

    private static InvHeaderDTO header(long id, InvTransactionDTO... rows) {
        return InvHeaderDTO.builder().id(id).checkId(id).code("IMPORT-" + id).transCode("GR-01")
                .transDate(DATE).documentDate(DATE).transaction("GR").transactions(List.of(rows)).build();
    }

    private static InvTransactionDTO row(long checkId, String location) {
        return InvTransactionDTO.builder().checkId(checkId).itemId(20L).itemCode("ITEM-1")
                .siteId(30L).warehouseId(35L).warehouseCode("WH-1")
                .locationId(location == null ? null : Long.valueOf(location))
                .unit("EA").quantity(BigDecimal.ONE).build();
    }

    private static class TestImport extends AbstractImportHandler {
        private final TransactionType type;
        int processed;
        boolean saved;

        TestImport() {
            this(TransactionType.GR);
        }

        TestImport(TransactionType type) {
            this.type = type;
            mdItemExchangeService = mock(MdItemExchangeService.class);
            when(mdItemExchangeService.convertQuantity(anyLong(), anyString(), anyString(), any(), any(ItemDTO.class)))
                    .thenReturn(BigDecimal.ONE);
        }

        @Override
        public TransactionType getType() {
            return type;
        }

        @Override
        protected boolean supportsImportTransType(String transType, String transactionType) {
            return type.getValue().equals(transType);
        }

        @Override
        public RefTransactionResponse initData(RequestContext context, List<InvHeaderDTO> headers) {
            RefTransactionResponse refs = new RefTransactionResponse();
            TransactionTypeDTO transactionType = new TransactionTypeDTO();
            transactionType.setType(type.getValue());
            refs.setTransactionTypeDTOMap(Map.of("GR-01", transactionType));
            String dateKey = DateUtils.formatDate(DATE, DateUtils.PATTERN_DATE_FORMAT_DMY);
            refs.setPeriodDTOMap(Map.of(dateKey, PeriodDTO.builder().code("202610").build()));
            refs.setCheckPeriodDTOMap(Map.of(dateKey, CheckPeriodDTO.builder().open(true).build()));
            refs.setItemDTOMap(Map.of("ITEM-1", ItemDTO.builder().id(20L).code("ITEM-1").unit("EA").build()));
            refs.setWarehouseDTOMap(Map.of("WH-1", WarehouseDTO.builder().id(35L).siteId(30L).build()));
            return refs;
        }

        @Override
        public void initHeader(RequestContext context, InvHeaderDTO header) {
            // Bỏ sinh mã/API ngoài trong fixture; vòng kiểm header/import và kiểm trùng vẫn chạy thật.
        }

        @Override
        protected void validateImportRecord(InvHeaderDTO header, BaseTransactionDTO row,
                RefTransactionResponse refs, ImportErrors errors) {
            // Fixture bắt đầu từ ảnh đã qua validate tham chiếu, không thay logic kiểm trùng đang kiểm.
        }

        @Override
        protected void processImportRecord(RequestContext context, InvHeaderDTO header, BaseTransactionDTO row,
                RefTransactionResponse refs, ImportErrors errors) {
            processed++;
        }

        @Override
        protected void saveBatchAll(RequestContext context, List<InvHeaderDTO> headers, RefTransactionResponse refs) {
            saved = true;
        }

        @Override
        protected ImportErrors createSerialDrafts(RequestContext context, List<InvHeaderDTO> headers) {
            return new ImportErrors();
        }

        @Override
        protected void saveBatchOtherAll(Connection connection, RequestContext context, RefTransactionResponse refs) {
        }
    }
}
