package com.xdp.inv.service.stock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.stock.HistoricalStockValidator.Document;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import javax.sql.DataSource;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.argThat;

class HistoricalStockValidatorTest {

    @Test
    void missingMdConfigurationCannotBeTreatedAsSuccessfulValidation() throws Exception {
        Connection connection = connectionReturning(Map.of("reason", "SOURCE"));
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        BusinessException failure = new BusinessException(ValidationCode.item_validate_usage_query_failed);
        when(catalog.itemsWithExchangesByIds(any(), any())).thenThrow(failure);
        HistoricalStockValidator validator = new HistoricalStockValidator(mock(DataSource.class),
                new ObjectMapper().findAndRegisterModules(), catalog);

        assertThatThrownBy(() -> validator.validate(connection, RequestContext.of(137L, "tester"),
                List.of(new Document(1L, "GI-1", "GI", "GI-OTHER", null, Instant.EPOCH))))
                .isSameAs(failure);

        verify(connection, never()).prepareStatement(argThat(sql -> sql.contains("WITH md_items AS")));
    }

    @Test
    void historicalQueryUsesMdConfigurationAndKeepsSnapshotConversionAndFailureOnMissingItems() {
        assertThat(HistoricalStockSql.VALIDATE).contains("FROM md_exchanges e", "LEFT JOIN md_items i",
                        "r.quantity*r.base_quantity/r.line_quantity", "ROWS UNBOUNDED PRECEDING",
                        "r.base_amount IS NULL", "r.trans_date IS NULL", "BOOL_OR(proposed) proposed",
                        "prior.receipts::text receipts_before", "later.receipts::text receipts_after",
                        "current_stock.on_hand current_on_hand", "FROM first_failure f",
                        "COALESCE(f.location_id,0)<=0 OR m.location_id=f.location_id")
                .doesNotContain("JOIN scm_inv_service.item ", "FROM scm_inv_service.item_exchange ",
                        "JOIN scm_inv_service.site ", "JOIN scm_inv_service.warehouse ", "JOIN scm_inv_service.warehouse_location ");
    }
    @ParameterizedTest
    @CsvSource({"GI,GI-OTHER,true", "GI,GI-MATERIAL,true", "TRANSFER,TRANSFER,true", "ADJ,ADJ-OUT,true",
            "ADJ-OUT,ADJ-OUT,true", "ADJ,ADJ-IN,false", "ADJ,ADJ-COST,false", "GR,GR-PROD,false"})
    void onlyPhysicalIssuesRequireHistoricalStock(String transaction, String transType, boolean required) {
        Document document = new Document(1L, "TEST", transaction, transType, null, Instant.EPOCH);
        assertThat(document.consumesStock()).isEqualTo(required);
        assertThat(new Document(1L, "TEST", transaction, transType, "DOCUMENT-CANCEL", Instant.EPOCH)
                .consumesStock()).isFalse();
    }

    @Test
    void receiptsDoNotAddADatabaseRead() {
        DataSource source = mock(DataSource.class);
        HistoricalStockValidator validator = new HistoricalStockValidator(source, new ObjectMapper(), mock(MdInventoryCatalog.class));
        validator.validate(RequestContext.of(137L, "test"),
                new Document(1L, "GR-1", "GR", "GR-PROD", null, Instant.EPOCH));
        verifyNoInteractions(source);
    }

    @Test
    void missingTransDateFailsBeforeReadingDatabaseInsteadOfUsingDocumentDateOrCurrentTime() {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        HistoricalStockValidator validator = new HistoricalStockValidator(source, new ObjectMapper(), mock(MdInventoryCatalog.class));
        assertThatThrownBy(() -> validator.validate(connection, RequestContext.of(137L, "test"),
                List.of(new Document(1L, "GI-1", "GI", "GI-OTHER", null, null))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.inv_header_validate_required_trans_date.getCode()));
        verifyNoInteractions(source, connection);
    }

    @Test
    void sqlFailureKeepsItsCauseAndDoesNotExposeSqlInTheBusinessError() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(connection.prepareStatement(anyString())).thenThrow(new SQLException("private SQL details", "42703"));
        HistoricalStockValidator validator = new HistoricalStockValidator(source,
                new ObjectMapper().findAndRegisterModules(), catalog());
        assertThatThrownBy(() -> validator.validate(connection, RequestContext.of(137L, "test"),
                List.of(new Document(1L, "GI-1", "GI", "GI-OTHER", null, Instant.EPOCH))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_datasource_unavailable.getCode());
                    assertThat(failure.getMessage()).doesNotContain("private SQL", "SELECT ");
                    assertThat(failure.getCause()).isNotNull();
                });
    }

    @ParameterizedTest
    @CsvSource({
            "QUANTITY,LOT,inv_header_historical_stock_insufficient,Không đủ tồn tại thời điểm giao dịch.,-1.00000001",
            "QUANTITY,WAREHOUSE,inv_header_historical_stock_insufficient,Không đủ tồn tại thời điểm giao dịch.,-1.00000001",
            "QUANTITY,WAREHOUSE,inv_header_historical_stock_negative_balance,Không đủ tồn tại thời điểm giao dịch.,1.00000001",
            "LOT,LOT,inv_header_historical_stock_lot_required,Chưa có phân bổ lô hợp lệ cho giao dịch giảm tồn.,-1.00000001",
            "SOURCE,WAREHOUSE,inv_header_historical_stock_source_invalid,"
                    + "Chứng từ nguồn thiếu ngày giao dịch hoặc sai số lượng/quy đổi đơn vị.,-1.00000001"
    })
    @ExtendWith(OutputCaptureExtension.class)
    void failuresShowTimeStockAndQuantityWithoutIdsAndLogFullDiagnostics(
            String reason, String kind, ValidationCode expectedCode, String expectedDetail,
            String movement, CapturedOutput output) throws Exception {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("reason", reason);
        error.put("kind", kind);
        error.put("requested_codes", "GI-CURRENT");
        error.put("requested_ids", "1");
        error.put("code", "GI-LATER");
        error.put("item_code", "HH001");
        error.put("item_name", "Hàng kiểm thử");
        error.put("site_code", "SITE-A");
        error.put("warehouse_code", "WH-A");
        boolean hasLocation = "LOT".equals(kind);
        error.put("location_code", hasLocation ? "LOC-A" : null);
        error.put("lot_code", "LOT-A");
        error.put("header_id", 9007199254740991L);
        error.put("item_id", 1753518093597210L);
        error.put("site_id", 663087947882240L);
        error.put("warehouse_id", 663089525026560L);
        error.put("location_id", 663089525026561L);
        error.put("stock_lot_id", 698993702153984L);
        error.put("site_name", "Nhà máy A");
        error.put("warehouse_name", "Kho A");
        error.put("trans_date", Timestamp.from(Instant.parse("2026-10-29T02:00:00Z")));
        error.put("delta", new BigDecimal(movement));
        boolean increase = new BigDecimal(movement).signum() > 0;
        error.put("balance_before", new BigDecimal(increase ? "-1.00000002" : "1.00000000"));
        error.put("balance_after", new BigDecimal("-0.00000001"));
        error.put("stock_unit", "PCS");
        error.put("current_on_hand", new BigDecimal("12.34000000"));
        boolean quantityFailure = "QUANTITY".equals(reason);
        error.put("receipts_before", quantityFailure
                ? "[{\"code\":\"GR-PREV\",\"trans_date\":\"2026-10-28T00:00:00+07:00\",\"quantity\":1.5}]" : null);
        error.put("receipt_count", quantityFailure ? 1L : 0L);
        error.put("increase_total", new BigDecimal("1.5"));
        error.put("decrease_total", new BigDecimal(increase ? "2.50000002" : "0.5"));
        error.put("decrease_count", quantityFailure ? 1L : 0L);
        boolean hasLaterReceipts = quantityFailure && !increase;
        error.put("receipts_after", hasLaterReceipts
                ? "[{\"code\":\"GR-NEXT\",\"trans_date\":\"2026-10-30T00:00:00+07:00\",\"quantity\":1}]" : null);
        error.put("later_receipt_count", hasLaterReceipts ? 1L : 0L);
        Connection connection = connectionReturning(error);
        HistoricalStockValidator validator = new HistoricalStockValidator(mock(DataSource.class),
                new ObjectMapper().findAndRegisterModules(), catalog());

        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> validator.validate(connection, RequestContext.of(137L, "test"),
                        List.of(new Document(1L, "GI-CURRENT", "GI", "GI-OTHER", null, Instant.EPOCH))));

        assertThat(failure.getCode()).isEqualTo(expectedCode.getCode());
        for (String bundle : List.of("message.properties", "message_vi.properties", "message_lo.properties")) {
            Properties messages = new Properties();
            try (InputStream stream = getClass().getResourceAsStream("/language/" + bundle)) {
                assertThat(stream).isNotNull();
                messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            String message = new MessageFormat(messages.getProperty(expectedCode.getMsg()), Locale.ROOT)
                    .format(failure.getArgs());
            assertThat(message).as(bundle).contains("GI-LATER", "HH001", "Hàng kiểm thử", "SITE-A", "WH-A")
                    .doesNotContain("GI-CURRENT", "ID ", "WAREHOUSE", "Nhà máy A", "Kho A",
                            "9007199254740991", "1753518093597210", "663087947882240", "663089525026560",
                            "663089525026561", "698993702153984", "inv_transaction", "lot_history", "item_warehouse")
                    .doesNotContainPattern("\\{\\d+}");
            if ("QUANTITY".equals(reason)) {
                assertThat(message).contains("29/10/2026 09:00:00 GMT+7",
                        "1.00000001 PCS", "-0.00000001 PCS", "12.34 PCS", increase ? "-1.00000002 PCS" : "1 PCS")
                        .doesNotContain("GR-PREV", "28/10/2026 00:00:00", "+1.5 PCS");
            }
            assertThat(message.contains("GR-NEXT")).isEqualTo(hasLaterReceipts);
            if ("message_vi.properties".equals(bundle) && "QUANTITY".equals(reason) && !increase) {
                String storage = hasLocation ? ", vị trí LOC-A / LOT-A" : "";
                assertThat(message).isEqualTo("Phiếu GI-LATER: vào lúc 29/10/2026 09:00:00 GMT+7, "
                        + "hàng hóa HH001 (Hàng kiểm thử) ở nhà máy SITE-A, kho WH-A" + storage
                        + " còn 1 PCS. Xuất 1.00000001 PCS nên tồn âm -0.00000001 PCS. "
                        + "Vui lòng kiểm tra ngày xuất, số lượng và lô. Tổng tồn hiện tại tại HH001/WH-A/SITE-A"
                        + (hasLocation ? "/LOC-A" : "") + ": 12.34 PCS. "
                        + "(Các phiếu nhập/tăng liên quan sau thời điểm trên (1 phiếu), lần lượt là: "
                        + "GR-NEXT (30/10/2026 00:00:00, +1 PCS).)");
            }
            assertThat(message.contains("LOC-A")).isEqualTo(hasLocation);
            if (!hasLocation) {
                assertThat(message).doesNotContain("vị trí", "location", "ສະຖານທີ່");
            }
            if ("QUANTITY".equals(reason) && "LOT".equals(kind)) {
                assertThat(message).contains("LOT-A");
            } else {
                assertThat(message).doesNotContain("LOT-A");
            }
        }
        String source = "LOT".equals(kind) ? "lot_history / lot_master" : "item_warehouse_history / item_warehouse";
        assertThat(output.getAll()).contains("WARN", expectedDetail, "key=" + expectedCode.getMsg(),
                        "mã lỗi=" + expectedCode.getCode(), "công ty=137", "nguyên nhân=" + reason, "loại tồn=" + kind,
                        source, "phiếu đang xử lý=GI-CURRENT", "phiếu phát sinh lỗi=GI-LATER", "mã hàng=HH001",
                        "tên hàng=Hàng kiểm thử", "nhà máy=SITE-A", "kho=WH-A",
                        "vị trí=" + (hasLocation ? "LOC-A" : "-"), "lô=LOT-A",
                        "thời điểm=29/10/2026 09:00:00 GMT+7", "biến động=" + movement,
                        "tồn trước=" + (increase ? "-1.00000002" : "1"),
                        "tồn sau=-0.00000001", "đơn vị=PCS")
                .contains("phiếu ID=9007199254740991", "hàng ID=1753518093597210",
                        "nhà máy ID=663087947882240", "kho ID=663089525026560")
                .containsOnlyOnce("Kiểm tra tồn lịch sử thất bại:");
    }

    private static MdInventoryCatalog catalog() {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.enrichCatalogMaps(any(), anyList(), anyMap())).thenAnswer(call -> call.getArgument(1));
        return catalog;
    }

    @Test
    void unknownCurrentStockIsExplicitAndDoesNotHideTheHistoricalError() throws Exception {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("reason", "QUANTITY");
        error.put("kind", "WAREHOUSE");
        error.put("code", "GI-1");
        error.put("delta", new BigDecimal("-2"));
        error.put("balance_before", BigDecimal.ONE);
        error.put("balance_after", new BigDecimal("-1"));
        error.put("stock_unit", "KG");
        error.put("current_on_hand", null);
        HistoricalStockValidator validator = new HistoricalStockValidator(mock(DataSource.class),
                new ObjectMapper().findAndRegisterModules(), catalog());
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> validator.validate(connectionReturning(error), RequestContext.of(137L, "test"),
                        List.of(new Document(1L, "GI-1", "GI", "GI-OTHER", null, Instant.EPOCH))));
        assertThat(failure).isNotNull();
        assertThat(failure.getArgs()[26]).isEqualTo(0);
        for (String bundle : List.of("message.properties", "message_vi.properties", "message_lo.properties")) {
            Properties messages = new Properties();
            try (InputStream stream = getClass().getResourceAsStream("/language/" + bundle)) {
                messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            String message = new MessageFormat(messages.getProperty(
                    ValidationCode.inv_header_historical_stock_insufficient.getMsg()), Locale.ROOT)
                    .format(failure.getArgs());
            assertThat(message).contains("-1 KG").doesNotContain("- KG").doesNotContainPattern("\\{\\d+}");
            if ("message_vi.properties".equals(bundle)) {
                assertThat(message).contains("Tổng tồn hiện tại tại -/-/-: chưa xác định.");
            }
        }
    }

    private static Connection connectionReturning(Map<String, Object> error) throws SQLException {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        ResultSetMetaData metadata = mock(ResultSetMetaData.class);
        PreparedStatement itemStatement = mock(PreparedStatement.class);
        ResultSet itemRows = mock(ResultSet.class);
        ResultSetMetaData itemMetadata = mock(ResultSetMetaData.class);
        when(itemStatement.executeQuery()).thenReturn(itemRows);
        when(itemRows.next()).thenReturn(true, false);
        when(itemRows.getMetaData()).thenReturn(itemMetadata);
        when(itemMetadata.getColumnCount()).thenReturn(1);
        when(itemRows.getLong(1)).thenReturn(10L);
        when(connection.prepareStatement(anyString())).thenAnswer(call ->
                ((String) call.getArgument(0)).contains("requested_items AS") ? itemStatement : statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getMetaData()).thenReturn(metadata);
        when(metadata.getColumnCount()).thenReturn(error.size());
        int column = 1;
        for (Map.Entry<String, Object> entry : error.entrySet()) {
            when(metadata.getColumnLabel(column)).thenReturn(entry.getKey());
            when(resultSet.getObject(column)).thenReturn(entry.getValue());
            column++;
        }
        return connection;
    }
}
