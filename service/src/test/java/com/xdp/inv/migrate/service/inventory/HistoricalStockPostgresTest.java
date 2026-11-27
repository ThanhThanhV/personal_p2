package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.HistoricalStockValidator.Document;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.xdp.inv.migrate.service.inventory.InventoryDocumentPostgresTest.runFixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** SQL thật trong schema fixture có guard database/data_directory; không dùng database công ty hoặc H2. */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class HistoricalStockPostgresTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "historical-stock-test");

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void explainsEarlierAndLaterReceiptsOfTheSameBucketWithOptionalLocation(boolean hasLocation) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "1.2");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "2.2");
            allocation(sql, 21, 2, 500, "2.2", null);
            document(sql, 3, "GR", "2026-10-30T01:00:00Z", 1);
            line(sql, 31, 3, 500, "1");
            document(sql, 4, "GR", "2026-11-01T01:00:00Z", 5);
            line(sql, 41, 4, 500, "99");
            document(sql, 5, "GR", "2026-11-01T01:00:00Z", 1);
            line(sql, 51, 5, 500, "99");
            sql.execute("UPDATE fixture.inv_transaction SET warehouse_id=41 WHERE id=51");
            sql.execute("INSERT INTO fixture.warehouse_location(id,company_id,code) VALUES(501,137,'LOC-A')");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(900,137,20,'BOX','EA',2)");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,site_id,warehouse_id,location_id,"
                    + "unit,on_hand,allocated,available,status) VALUES"
                    + "(1000,137,20,30,40,NULL,'EA',0.67,0.17,0.5,1),"
                    + "(1001,137,20,30,40,501,'EA',0.2,0.2,0,1),"
                    + "(1002,137,20,30,40,502,'BOX',0.5,0,0.5,1),"
                    + "(1003,137,20,30,41,NULL,'EA',99,0,99,1),"
                    + "(1004,137,20,31,40,NULL,'EA',99,0,99,1),"
                    + "(1005,138,20,30,40,NULL,'EA',99,0,99,1),"
                    + "(1006,137,21,30,40,NULL,'EA',99,0,99,1),"
                    + "(1007,137,20,30,40,NULL,'EA',99,0,99,0)");
            if (hasLocation) {
                sql.execute("UPDATE fixture.inv_transaction SET location_id=501 WHERE id IN (11,21,31)");
                sql.execute("UPDATE fixture.lot_transaction SET location_id=501 WHERE inv_transaction_id=21");
            }
            BusinessException failure = catchThrowableOfType(BusinessException.class,
                    () -> validator(jdbc).validate(CONTEXT, request(2, "GI", "2026-10-27T01:00:00Z")));
            assertThat(failure).isNotNull();
            Object[] args = failure.getArgs();
            assertThat(args[11]).isEqualTo("1.2");
            assertThat(args[14]).isEqualTo("2.2");
            assertThat(args[16]).isEqualTo(hasLocation ? 1 : 0);
            assertThat(args[17].toString()).contains("DOC-1", "26/10/2026 08:00:00", "+1.2 EA");
            assertThat(args[18]).isEqualTo(1L);
            assertThat(args[20].toString()).contains("DOC-3", "30/10/2026 08:00:00", "+1 EA")
                    .doesNotContain("DOC-4", "DOC-5");
            assertThat(args[21]).isEqualTo(1L);
            assertThat(args[22]).isEqualTo("1");
            // Có vị trí thì tồn đúng vị trí; không có thì tổng kho, luôn cùng địa chỉ với thông báo.
            assertThat(args[25]).isEqualTo(hasLocation ? "0.2" : "1.87");
            assertThat(args[26]).isEqualTo(1);
            assertThat(args[27]).isEqualTo("ITEM/WH/SITE" + (hasLocation ? "/LOC-A" : ""));
        });
    }

    @ParameterizedTest
    @CsvSource({"EA,3,3,1", "BOX,3,6,1", "CRATE,3,1.5,1", "UNKNOWN,3,-,0"})
    void currentStockConversionNeverMasksAHistoricalShortage(
            String unit, String onHand, String total, int known) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-30T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "1");
            allocation(sql, 21, 2, 500, "1", null);
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate) VALUES"
                    + "(900,137,20,'BOX','EA',2),(901,137,20,'EA','CRATE',2)");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,site_id,warehouse_id,unit,on_hand)"
                    + " VALUES(1000,137,20,30,40,'" + unit + "'," + onHand + ")");
            BusinessException failure = catchThrowableOfType(BusinessException.class,
                    () -> validator(jdbc).validate(CONTEXT, request(2, "GI", "2026-10-27T01:00:00Z")));
            assertThat(failure).isNotNull();
            assertThat(failure.getArgs()[11]).isEqualTo("0");
            assertThat(failure.getArgs()[25]).isEqualTo(total);
            assertThat(failure.getArgs()[26]).isEqualTo(known);
        });
    }

    @ParameterizedTest
    @CsvSource({"GI,GI-OTHER", "ADJ-OUT,ADJ-OUT", "ADJ,ADJ-OUT", "TRANSFER,TRANSFER"})
    void rejectsIssueAdjustmentAndTransferBeforeReceiptAlthoughCurrentMasterHasStock(
            String transaction, String transType) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-30T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 2, transaction, "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "4");
            allocation(sql, 21, 2, 500, "4", transaction.equals("TRANSFER") ? "SOURCE" : null);
            Document request = new Document(2L, "DOC-2", transaction, transType, null,
                    Instant.parse("2026-10-27T01:00:00Z"));
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT, request))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> {
                        assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_historical_stock_insufficient.getCode());
                        assertThat(failure.getArgs()).contains("ITEM", "Vật tư kiểm thử", "SITE", "WH", "-4");
                        // Kho và lô cùng thiếu ở một mốc: ưu tiên tổng kho để người dùng thấy đủ lượng xuất.
                        assertThat(failure.getArgs()[0].toString()).contains("item_warehouse_history");
                        assertThat(failure.getArgs()[14]).isEqualTo("4");
                        assertThat(failure.getArgs()[15]).isEqualTo("");
                    });
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.lot_master WHERE id=500",
                    Map.of(), Integer.class)).isEqualTo(999);
        });
    }

    @Test
    void rejectsBackdateWhichHasEnoughAtIssueDateButMakesALaterIssueNegative() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-28T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 3, "GI", "2026-10-30T01:00:00Z", 1);
            line(sql, 31, 3, 500, "8");
            allocation(sql, 31, 3, 500, "8", null);
            document(sql, 4, "GR", "2026-11-01T01:00:00Z", 1);
            line(sql, 41, 4, 500, "20");
            document(sql, 2, "GI", "2026-10-29T01:00:00Z", 5);
            line(sql, 21, 2, 500, "5");
            allocation(sql, 21, 2, 500, "5", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-29T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure ->
                            assertThat(failure.getArgs()).contains("DOC-2", "DOC-3", "30/10/2026 08:00:00 GMT+7", "-3"));
        });
    }

    @Test
    void rejectsALaterLotEvenWhenTheSameWarehouseHasEnoughOlderLots() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 3, "GR", "2026-10-30T01:00:00Z", 1);
            line(sql, 31, 3, 501, "10");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 501, "4");
            allocation(sql, 21, 2, 501, "4", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> {
                        assertThat(failure.getArgs()[0].toString()).contains("lot_history / lot_master");
                        assertThat(failure.getArgs()).contains("LOT-501", "0", "-4");
                    });
        });
    }

    @Test
    void aggregatesRepeatedRowsAndImportHeadersInOneSelectWithoutWrites() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "2");
            allocation(sql, 21, 2, 500, "2", null);
            line(sql, 22, 2, 500, "1");
            allocation(sql, 22, 2, 500, "1", null);
            document(sql, 3, "GI", "2026-10-28T01:00:00Z", 5);
            line(sql, 31, 3, 500, "3");
            allocation(sql, 31, 3, 500, "3", null);
            AtomicInteger queries = new AtomicInteger();
            try (Connection connection = jdbc.getJdbcTemplate().getDataSource().getConnection()) {
                Connection counted = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                        new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                            if (method.getName().equals("prepareStatement")) {
                                queries.incrementAndGet();
                                assertThat(args[0].toString()).doesNotContain("UPDATE ", "INSERT ", "DELETE ");
                            }
                            try {
                                return method.invoke(connection, args);
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                        });
                assertThatThrownBy(() -> validator(jdbc).validate(counted, CONTEXT, List.of(
                        request(2, "GI", "2026-10-27T01:00:00Z"), request(3, "GI", "2026-10-28T01:00:00Z"))))
                        .isInstanceOfSatisfying(BusinessException.class, failure ->
                                assertThat(failure.getArgs()).contains("DOC-2, DOC-3", "-1"));
            }
            assertThat(queries).hasValue(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_header WHERE status=5",
                    Map.of(), Integer.class)).isEqualTo(2);
        });
    }

    @Test
    void approvedDocumentIsReplacedExactlyOnceAndAnOverrideDateIsUsed() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 1);
            line(sql, 21, 2, 500, "4");
            allocation(sql, 21, 2, 500, "4", null);
            HistoricalStockValidator validator = validator(jdbc);
            assertThatCode(() -> validator.validate(CONTEXT, request(2, "GI", "2026-10-27T01:00:00Z")))
                    .doesNotThrowAnyException();
            assertThatThrownBy(() -> validator.validate(CONTEXT, request(2, "GI", "2026-10-25T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure ->
                            assertThat(failure.getArgs()).contains("25/10/2026 08:00:00 GMT+7", "-4"));
        });
    }

    @Test
    void prefersActualSplitLotAllocationsOverTheScalarLotOnTheTransaction() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 501, "4");
            allocation(sql, 21, 2, 500, "4", null);
            assertThatCode(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z"))).doesNotThrowAnyException();
        });
    }

    @Test
    void frozenBaseSnapshotWinsOverChangedExchangeAndMissingLegacyAllocations() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "1");
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_quantity=10 WHERE id=11");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(300,137,20,'BOX','EA',20)");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "8");
            allocation(sql, 21, 2, 500, "8", null);
            assertThatCode(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z"))).doesNotThrowAnyException();
            sql.execute("UPDATE fixture.lot_transaction SET quantity=12 WHERE inv_transaction_id=21");
            sql.execute("UPDATE fixture.inv_transaction SET quantity=12,base_quantity=12 WHERE id=21");
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getArgs()).contains("-2"));
        });
    }

    @Test
    void transferUsesOnlySourceLotAndKeepsTargetWarehouseSeparate() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 2, "TRANSFER", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "4");
            allocation(sql, 21, 2, 500, "4", "SOURCE");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,lot_id,unit,quantity,ref_type)"
                    + " VALUES(20000,137,2,21,20,30,41,0,'EA',4,'TARGET')");
            assertThatCode(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "TRANSFER", "2026-10-27T01:00:00Z"))).doesNotThrowAnyException();
        });
    }

    @Test
    void ignoresPendingReceiptsAndOtherTenantStock() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 2);
            line(sql, 11, 1, 500, "100");
            document(sql, 3, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 31, 3, 500, "100");
            sql.execute("UPDATE fixture.inv_header SET company_id=138 WHERE id=3");
            sql.execute("UPDATE fixture.inv_transaction SET company_id=138 WHERE id=31");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "4");
            allocation(sql, 21, 2, 500, "4", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z"))).isInstanceOf(BusinessException.class);
        });
    }

    @Test
    void reportsMissingLotAndUnknownHistoricalUnitsInsteadOfAssumingStock() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 0, "4");
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                            .isEqualTo(ValidationCode.inv_header_historical_stock_lot_required.getCode()));
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=500 WHERE id=21");
            sql.execute("UPDATE fixture.inv_transaction SET unit='UNKNOWN',base_quantity=NULL WHERE id=11");
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                            .isEqualTo(ValidationCode.inv_header_historical_stock_source_invalid.getCode()));
        });
    }

    @Test
    void approvedCancellationRestoresQuantityWithTheCorrectSign() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-25T01:00:00Z", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-26T01:00:00Z", 1);
            line(sql, 21, 2, 500, "5");
            allocation(sql, 21, 2, 500, "5", null);
            document(sql, 3, "GI", "2026-10-27T01:00:00Z", 1);
            line(sql, 31, 3, 500, "5");
            allocation(sql, 31, 3, 500, "5", null);
            sql.execute("UPDATE fixture.inv_header SET ref_type='DOCUMENT-CANCEL' WHERE id=3");
            document(sql, 4, "GI", "2026-10-28T01:00:00Z", 5);
            line(sql, 41, 4, 500, "4");
            allocation(sql, 41, 4, 500, "4", null);
            assertThatCode(() -> validator(jdbc).validate(CONTEXT,
                    request(4, "GI", "2026-10-28T01:00:00Z"))).doesNotThrowAnyException();
        });
    }

    @Test
    void rejectsIssueEarlierThanReceiptWithinTheSameVietnamDay() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-27T15:00:00Z", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-26T18:00:00Z", 5);
            line(sql, 21, 2, 500, "5");
            allocation(sql, 21, 2, 500, "5", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-26T18:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure ->
                            assertThat(failure.getArgs()).contains("27/10/2026 01:00:00 GMT+7", "-5"));
        });
    }

    @Test
    void laterIssueInTheSameDayIsAlsoProtectedWhenBackdating() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-27T02:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            document(sql, 3, "GI", "2026-10-27T04:00:00Z", 1);
            line(sql, 31, 3, 500, "8");
            allocation(sql, 31, 3, 500, "8", null);
            document(sql, 2, "GI", "2026-10-27T03:00:00Z", 5);
            line(sql, 21, 2, 500, "5");
            allocation(sql, 21, 2, 500, "5", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T03:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure ->
                            assertThat(failure.getArgs()).contains("DOC-3", "27/10/2026 11:00:00 GMT+7", "-3"));
        });
    }

    @Test
    void receiptAndIssueAtTheSameInstantUseDeterministicIncreaseBeforeDecrease() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-27T09:00:00+07:00", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-27T02:00:00Z", 5);
            line(sql, 21, 2, 500, "5");
            allocation(sql, 21, 2, 500, "5", null);
            assertThatCode(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T02:00:00Z"))).doesNotThrowAnyException();
        });
    }

    private static HistoricalStockValidator validator(NamedParameterJdbcTemplate jdbc) {
        String schema = jdbc.queryForObject("SELECT relnamespace::regnamespace::text FROM pg_class"
                + " WHERE oid='scm_inv_service.inv_header'::regclass", Map.of(), String.class);
        HistoricalStockValidator validator = new HistoricalStockValidator(jdbc.getJdbcTemplate().getDataSource(),
                new ObjectMapper().findAndRegisterModules(), StockCatalogTestFixture.catalog(jdbc, schema));
        ReflectionTestUtils.setField(validator, "schema", schema);
        return validator;
    }

    @Test
    void warehouseTimelineIsCheckedEvenWhenTheSelectedLotHasEnough() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-25T01:00:00Z", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-26T01:00:00Z", 1);
            line(sql, 21, 2, 501, "4");
            allocation(sql, 21, 2, 501, "4", null);
            document(sql, 3, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 31, 3, 500, "3");
            allocation(sql, 31, 3, 500, "3", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(3, "GI", "2026-10-27T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> {
                        assertThat(failure.getArgs()[0].toString()).contains("item_warehouse_history / item_warehouse");
                        assertThat(failure.getArgs()).contains("1", "-2");
                    });
        });
    }

    @Test
    void missingSourceTransDateDoesNotUseItsCreateDateAsAReceiptDate() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-26T01:00:00Z", 1);
            line(sql, 11, 1, 500, "10");
            sql.execute("UPDATE fixture.inv_header SET trans_date=NULL WHERE id=1");
            document(sql, 2, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 21, 2, 500, "4");
            allocation(sql, 21, 2, 500, "4", null);
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(2, "GI", "2026-10-27T01:00:00Z")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                            .isEqualTo(ValidationCode.inv_header_historical_stock_source_invalid.getCode()));
        });
    }

    @Test
    void releasedWmsApprovalIsNotCountedAsPostedPhysicalStock() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            labels(sql);
            document(sql, 1, "GR", "2026-10-25T01:00:00Z", 1);
            line(sql, 11, 1, 500, "5");
            document(sql, 2, "GI", "2026-10-26T01:00:00Z", 1);
            line(sql, 21, 2, 500, "5");
            allocation(sql, 21, 2, 500, "5", null);
            sql.execute("UPDATE fixture.inv_header SET data='{\"wmsGiExecutionState\":\"RELEASED\"}' WHERE id=2");
            document(sql, 3, "GI", "2026-10-27T01:00:00Z", 5);
            line(sql, 31, 3, 500, "4");
            allocation(sql, 31, 3, 500, "4", null);
            assertThatCode(() -> validator(jdbc).validate(CONTEXT,
                    request(3, "GI", "2026-10-27T01:00:00Z"))).doesNotThrowAnyException();
            sql.execute("UPDATE fixture.inv_header SET data='{\"wmsGiExecutionState\":\"POSTED\"}' WHERE id=2");
            assertThatThrownBy(() -> validator(jdbc).validate(CONTEXT,
                    request(3, "GI", "2026-10-27T01:00:00Z"))).isInstanceOf(BusinessException.class);
        });
    }

    private static Document request(long id, String transaction, String date) {
        return new Document(id, "DOC-" + id, transaction, transaction, null, Instant.parse(date));
    }

    private static void labels(Statement sql) throws Exception {
        sql.execute("UPDATE fixture.item SET name='Vật tư kiểm thử'");
        sql.execute("INSERT INTO fixture.site(id,company_id,code) VALUES(30,137,'SITE')");
        sql.execute("INSERT INTO fixture.warehouse(id,company_id,code) VALUES(40,137,'WH')");
        sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,code,available)"
                + " VALUES(500,137,20,30,40,'LOT-500',999),(501,137,20,30,40,'LOT-501',999)");
    }

    private static void document(Statement sql, long id, String transaction, String date, int status) throws Exception {
        sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date,status) VALUES("
                + id + ",137,'DOC-" + id + "','" + transaction + "','" + transaction + "','" + date + "'," + status + ")");
    }

    private static void line(Statement sql, long id, long header, long lot, String quantity) throws Exception {
        sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                + "lot_id,unit,quantity,base_unit,base_quantity) VALUES(" + id + ",137," + header
                + ",20,30,40," + lot + ",'EA'," + quantity + ",'EA'," + quantity + ")");
    }

    private static void allocation(Statement sql, long transaction, long header, long lot,
                                   String quantity, String side) throws Exception {
        sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                + "site_id,warehouse_id,lot_id,unit,quantity,ref_type) VALUES(" + (10000 + transaction)
                + ",137," + header + "," + transaction + ",20,30,40," + lot + ",'EA'," + quantity + ","
                + (side == null ? "NULL" : "'" + side + "'") + ")");
    }
}
