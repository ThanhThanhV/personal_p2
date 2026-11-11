package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest.ModeSum;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.stock.ItemWarehouseAvailabilityService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static com.xdp.inv.migrate.service.inventory.AvailabilityPostgresFixture.runFixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;

/** Tái dùng cluster loopback/database/data_directory guard và schema UUID; không đọc DB công ty, không H2. */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class ItemWarehouseAvailabilityPostgresTest {

    private static final Instant FROM = Instant.parse("2026-10-02T00:00:00Z");

    private static final Instant TO = Instant.parse("2026-10-03T00:00:00Z");

    @Test
    void rawStockKeepsIdsAndRemainingHoldTotalsWithoutCatalogJoinsOrCountingParentAndChildTwice() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);

            ItemWarehouseAvailabilityResponse response = repository(jdbc).search(137L, request(), null, false);
            assertThat(response.getTotalElements()).isEqualTo(1);

            ItemWarehouseAvailabilityRow row = response.getContent().getFirst();
            assertThat(row.getItemCode()).isNull();
            assertThat(row.getItemName()).isNull();
            assertThat(row.getSiteCode()).isNull();
            assertThat(row.getSiteName()).isNull();
            assertThat(row.getWarehouseCode()).isNull();
            assertThat(row.getWarehouseName()).isNull();
            assertThat(row.getLocationId()).isNull();
            assertThat(row.getOnHand()).isEqualByComparingTo("100");
            assertThat(row.getAllocated()).isEqualByComparingTo("30");
            assertThat(row.getAvailable()).isEqualByComparingTo("70");
            assertThat(row.getAllocatedSo()).isEqualByComparingTo("20");
            assertThat(row.getAllocatedDo()).isNull();
            assertThat(row.getAllocatedGi()).isEqualByComparingTo("10");

            // Khả dụng tính lại từ tồn và giữ chính thức, không trả cache available đang lệch.
            sql.execute("UPDATE fixture.item_warehouse SET allocated=35,available=66 WHERE id=500");
            row = repository(jdbc).search(137L, request(), null, false).getContent().getFirst();
            assertThat(row.getAllocated()).isEqualByComparingTo("35");
            assertThat(row.getAvailable()).isEqualByComparingTo("65");
        });
    }

    @Test
    void historicalRangeUsesSignedMovementsExactInstantsAndReversalsInsteadOfSnapshots() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            movement(sql, 1, "2026-10-01T23:59:59.999999Z", "INCREASE", "100");
            movement(sql, 2, "2026-10-02T00:00:00Z", "DECREASE", "10");
            movement(sql, 3, "2026-10-02T00:00:00.000001Z", "INCREASE", "5.123456");
            movement(sql, 4, "2026-10-03T00:00:00Z", "DECREASE", "9");
            movement(sql, 5, "2026-10-02T12:00:00Z", "DECREASE", "3");
            movement(sql, 6, "2026-10-02T12:00:01Z", "INCREASE", "3");
            sql.execute("UPDATE fixture.item_warehouse_history SET cancelled=true WHERE id=5");

            movement(sql, 7, "2026-10-02T13:00:00Z", "INCREASE", "999");
            sql.execute("UPDATE fixture.inv_header SET status=5 WHERE id=107");
            movement(sql, 8, "2026-10-02T13:00:00Z", "INCREASE", "999");
            sql.execute("UPDATE fixture.item_warehouse_history SET status=0 WHERE id=8");
            movement(sql, 9, "2026-10-02T13:00:00Z", "INCREASE", "999");
            sql.execute("UPDATE fixture.inv_header SET data='{\"wmsGiExecutionState\":\"RELEASED\"}' WHERE id=109");

            ItemWarehouseAvailabilityRequest request = request();
            request.setFromDate(FROM);
            ItemWarehouseAvailabilityRow row = repository(jdbc).search(137L, request, TO, true).getContent().getFirst();

            assertThat(row.getOnHand()).isEqualByComparingTo("95.123456");
            assertThat(row.getAllocated()).isEqualByComparingTo("30");
            assertThat(row.getAvailable()).isEqualByComparingTo("65.123456");
            assertThat(row.getAllocatedSo()).isEqualByComparingTo("20");
            assertThat(row.getAllocatedGi()).isEqualByComparingTo("10");

            request.setFromDate(Instant.parse("2026-10-02T07:00:00+07:00"));
            assertThat(repository(jdbc).search(137L, request, TO, true).getContent().getFirst().getOnHand())
                    .isEqualByComparingTo(row.getOnHand());

            request.setFromDate(null);
            row = repository(jdbc).search(137L, request, TO, true).getContent().getFirst();
            assertThat(row.getOnHand()).isEqualByComparingTo("95.123456");
            assertThat(row.getAvailable()).isEqualByComparingTo("65.123456");
        });
    }

    @Test
    void historicalStockNeverBorrowsCurrentOrFutureStockAndStillSubtractsCurrentHolds() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            movement(sql, 1, "2026-10-03T00:00:00Z", "INCREASE", "100");

            ItemWarehouseAvailabilityRequest request = request();
            request.setFromDate(FROM);
            ItemWarehouseAvailabilityRow historical = repository(jdbc).search(137L, request, TO, true)
                    .getContent().getFirst();

            assertThat(historical.getOnHand()).isZero();
            assertThat(historical.getAllocated()).isEqualByComparingTo("30");
            assertThat(historical.getAvailable()).isEqualByComparingTo("-30");
            assertThat(historical.getAllocatedSo()).isEqualByComparingTo("20");
            assertThat(historical.getAllocatedGi()).isEqualByComparingTo("10");

            ItemWarehouseAvailabilityRow current = repository(jdbc).search(137L, request(), null, false)
                    .getContent().getFirst();

            assertThat(current.getOnHand()).isEqualByComparingTo("100");
            assertThat(current.getAllocated()).isEqualByComparingTo(historical.getAllocated());
            assertThat(current.getAvailable()).isEqualByComparingTo("70");
        });
    }

    @Test
    void filtersLocationsAndTenantsAndRetainsHistoricalAndOrphanAllocationBuckets() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            movement(sql, 1, "2026-10-01T00:00:00Z", "INCREASE", "7");
            sql.execute("UPDATE fixture.item_warehouse_history SET location_id=40 WHERE id=1");
            sql.execute("INSERT INTO fixture.warehouse_location(id,company_id,code,name)"
                    + " VALUES(40,137,'LOC','Vị trí')");

            ItemWarehouseAvailabilityRequest request = request();
            request.setLocationIds(Set.of(40L));
            request.setSiteIds(Set.of(30L));
            request.setWarehouseIds(Set.of(31L));
            ItemWarehouseAvailabilityRow row = repository(jdbc).search(137L, request, TO, true)
                    .getContent().getFirst();

            assertThat(row.getLocationCode()).isNull();
            assertThat(row.getLocationName()).isNull();
            assertThat(row.getOnHand()).isEqualByComparingTo("7");
            assertThat(row.getAllocated()).isZero();
            assertThat(row.getAvailable()).isEqualByComparingTo("7");
            assertThat(row.getAllocatedSo()).isNull();
            assertThat(row.getAllocatedDo()).isNull();
            assertThat(row.getAllocatedGi()).isNull();

            assertThat(new ObjectMapper().valueToTree(row).has("allocatedSo")).isFalse();
            assertThat(repository(jdbc).search(137L, request, null, false).getContent()).isEmpty();

            request.setLocationIds(null);
            request.setSiteIds(Set.of(999L));
            assertThat(repository(jdbc).search(137L, request, TO, true).getTotalElements()).isZero();

            request.setSiteIds(null);
            request.setWarehouseIds(Set.of(999L));
            assertThat(repository(jdbc).search(137L, request, TO, true).getTotalElements()).isZero();

            request.setWarehouseIds(null);
            ItemWarehouseAvailabilityRow foreign = repository(jdbc).search(138L, request, TO, true)
                    .getContent().getFirst();
            assertThat(foreign.getAllocated()).isEqualByComparingTo("100");
            assertThat(foreign.getAllocatedSo()).isEqualByComparingTo("100");
            assertThat(foreign.getItemCode()).isNull();
            assertThat(foreign.getSiteCode()).isNull();
            assertThat(foreign.getWarehouseCode()).isNull();

            sql.execute("DELETE FROM fixture.item_warehouse WHERE id=500");
            row = repository(jdbc).search(137L, request, null, false).getContent().getFirst();
            assertThat(row.getOnHand()).isZero();
            assertThat(row.getAllocated()).isEqualByComparingTo("30");
            assertThat(row.getAvailable()).isEqualByComparingTo("-30");
            assertThat(row.getAllocatedSo()).isEqualByComparingTo("20");
            assertThat(row.getAllocatedGi()).isEqualByComparingTo("10");
        });
    }

    @Test
    void emptyPagesKeepTotalCountAndFiltersDoNotChangeHoldTotals() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            ItemWarehouseAvailabilityRepo repository = repository(jdbc);
            ItemWarehouseAvailabilityRequest request = request();
            ItemWarehouseAvailabilityRow row = repository.search(137L, request, null, false).getContent().getFirst();
            assertThat(row.getAllocated()).isEqualByComparingTo("30");
            assertThat(row.getAllocatedSo()).isEqualByComparingTo("20");
            assertThat(row.getAllocatedGi()).isEqualByComparingTo("10");

            request.setPage(Integer.MAX_VALUE);
            ItemWarehouseAvailabilityResponse empty = repository.search(137L, request, null, false);
            assertThat(empty.getContent()).isEmpty();
            assertThat(empty.getTotalElements()).isEqualTo(1);

            request.setPage(0);
            request.setItemIds(Set.of(999L));
            assertThat(repository.search(137L, request, TO, true).getTotalElements()).isZero();
        });
    }

    @Test
    void oneSelectPerPageAndNoHistoryReadWithoutDates() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            AtomicInteger selects = new AtomicInteger();
            NamedParameterJdbcTemplate counted = new NamedParameterJdbcTemplate(
                    jdbc.getJdbcTemplate().getDataSource()) {
                @Override
                public <T> T queryForObject(String query, SqlParameterSource params, RowMapper<T> mapper) {
                    selects.incrementAndGet();
                    assertThat(query).doesNotContain("item_warehouse_history", "AS MATERIALIZED", "UPDATE ", "DELETE ",
                            "inv_header", "wms_request_header", "allocation_details", "ranked_allocations",
                            "ROW_NUMBER");

                    return super.queryForObject(query, params, mapper);
                }
            };

            ItemWarehouseAvailabilityRepo reference = repository(jdbc);
            ItemWarehouseAvailabilityRepo repository = new ItemWarehouseAvailabilityRepo(counted, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "schema", ReflectionTestUtils.getField(reference, "schema"));

            assertThat(repository.search(137L, request(), null, false).getContent()).hasSize(1);
            assertThat(selects).hasValue(1);
        });
    }

    @Test
    void separatesSoDoAndGiWhileOtherHoldsStillReduceAvailabilityAndLocationTypesStaySeparate() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            sql.execute("""
                    INSERT INTO fixture.item_warehouse_allocation (
                        id, company_id, item_id, site_id, warehouse_id, location_type,
                        type, header_id, state, remaining_quantity
                    ) VALUES
                        (10, 137, 20, 30, 31, 'WAREHOUSE', 'DO', 10, 'HOLD', 2),
                        (11, 137, 20, 30, 31, 'WAREHOUSE', 'REQ_TRANSFER', 11, 'HOLD', 3),
                        (12, 137, 20, 30, 31, 'WAREHOUSE', 'TRANSFER', 12, 'CONFIRMED', 4),
                        (13, 137, 20, 30, 31, 'WAREHOUSE', 'OTHER', 13, 'HOLD', 5),
                        (14, 137, 20, 30, 31, 'STAGING', 'GI', 14, 'HOLD', 6)
                    """);
            sql.execute("UPDATE fixture.item_warehouse SET allocated = 44, available = 56 WHERE id = 500");

            ItemWarehouseAvailabilityResponse response = repository(jdbc).search(137L, request(), null, false);

            assertThat(response.getTotalElements()).isEqualTo(2);
            assertThat(response.getContent()).filteredOn(row -> "WAREHOUSE".equals(row.getLocationType()))
                    .singleElement().satisfies(row -> {
                        assertThat(row.getOnHand()).isEqualByComparingTo("100");
                        assertThat(row.getAllocated()).isEqualByComparingTo("44");
                        assertThat(row.getAvailable()).isEqualByComparingTo("56");
                        assertThat(row.getAllocatedSo()).isEqualByComparingTo("20");
                        assertThat(row.getAllocatedDo()).isEqualByComparingTo("2");
                        assertThat(row.getAllocatedGi()).isEqualByComparingTo("10");
                    });

            assertThat(response.getContent()).filteredOn(row -> "STAGING".equals(row.getLocationType()))
                    .singleElement().satisfies(row -> {
                        assertThat(row.getOnHand()).isZero();
                        assertThat(row.getAllocated()).isEqualByComparingTo("6");
                        assertThat(row.getAvailable()).isEqualByComparingTo("-6");
                        assertThat(row.getAllocatedSo()).isNull();
                        assertThat(row.getAllocatedDo()).isNull();
                        assertThat(row.getAllocatedGi()).isEqualByComparingTo("6");
                    });

            ItemWarehouseAvailabilityRequest request = request();
            request.setSize(1);
            ItemWarehouseAvailabilityResponse first = repository(jdbc).search(137L, request, null, false);

            request.setPage(1);
            ItemWarehouseAvailabilityResponse second = repository(jdbc).search(137L, request, null, false);

            assertThat(first.getTotalElements()).isEqualTo(2);
            assertThat(second.getTotalElements()).isEqualTo(2);
            assertThat(first.getContent().getFirst().getLocationType())
                    .isNotEqualTo(second.getContent().getFirst().getLocationType());
        });
    }

    @Test
    void pagesHundredsOfBucketsAndAggregatesAllHoldsWithoutReturningDetails() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            sql.execute("""
                    INSERT INTO fixture.item_warehouse (
                        id, company_id, item_id, site_id, warehouse_id, location_id,
                        location_type, unit, on_hand, allocated, available
                    )
                    SELECT 1000 + n, 137, 20, 30, 31, 10000 + n, 'WAREHOUSE', 'EA', 10, 3, 7
                    FROM generate_series(1, 501) n
                    """);

            sql.execute("""
                    INSERT INTO fixture.item_warehouse_allocation (
                        id, company_id, item_warehouse_id, item_id, site_id, warehouse_id, location_id,
                        location_type, type, header_id, state, remaining_quantity
                    )
                    SELECT 1000 + n * 3 + j, 137, 1000 + n, 20, 30, 31, 10000 + n, 'WAREHOUSE', 'GI', 2, 'HOLD', 1
                    FROM generate_series(1, 501) n
                    CROSS JOIN generate_series(1, 3) j
                    """);

            ItemWarehouseAvailabilityRequest request = request();
            request.setSize(200);

            ItemWarehouseAvailabilityResponse first = repository(jdbc).search(137L, request, null, false);
            assertThat(first.getTotalElements()).isEqualTo(502);
            assertThat(first.getContent()).hasSize(200);
            assertThat(first.getContent()).allSatisfy(row -> {
                assertThat(row.getAllocated()).isPositive();
                assertThat(row.getAvailable()).isEqualByComparingTo(row.getOnHand().subtract(row.getAllocated()));
                assertThat(row.getAllocatedGi()).isPositive();
            });

            request.setPage(2);
            ItemWarehouseAvailabilityResponse last = repository(jdbc).search(137L, request, null, false);
            assertThat(last.getTotalElements()).isEqualTo(502);
            assertThat(last.getContent()).hasSize(102).allSatisfy(row -> {
                assertThat(row.getAllocated()).isEqualByComparingTo("3");
                assertThat(row.getAvailable()).isEqualByComparingTo("7");
                assertThat(row.getAllocatedGi()).isEqualByComparingTo("3");
                assertThat(row.getAllocatedSo()).isNull();
                assertThat(row.getAllocatedDo()).isNull();
            });
        });
    }

    @Test
    void listGroupsBucketsAndItemsPerSiteWithSeparateUnitsAndTenantScopedCodes() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            sql.execute("""
                    INSERT INTO fixture.item(id,company_id,code,name,unit) VALUES
                        (21,137,'SECOND','Hàng thứ hai','EA'),
                        (22,137,'WEIGHT','Hàng cân','KG'),
                        (23,137,'EXCLUDED','Hàng ngoài bộ lọc','EA'),
                        (201,138,'ITEM','Hàng công ty khác','EA');
                    INSERT INTO fixture.site(id,company_id,code,name) VALUES
                        (40,137,'SITE2','Nhà máy 2'), (300,138,'SITE','Nhà máy công ty khác');
                    INSERT INTO fixture.warehouse(id,company_id,code,name) VALUES (32,137,'WH2','Kho 2');
                    INSERT INTO fixture.warehouse_location(id,company_id,code,name) VALUES (41,137,'LOC','Vị trí');
                    INSERT INTO fixture.item_warehouse(
                        id,company_id,item_id,site_id,warehouse_id,location_id,location_type,unit,on_hand,allocated
                    ) VALUES
                        (501,137,20,30,32,41,'WAREHOUSE','EA',50,5),
                        (502,137,21,30,31,NULL,'WAREHOUSE','EA',200,20),
                        (503,137,22,30,31,NULL,'WAREHOUSE','KG',10,2),
                        (504,137,20,40,42,NULL,'WAREHOUSE','EA',80,10),
                        (505,137,21,40,42,NULL,'WAREHOUSE','EA',120,40),
                        (506,137,23,30,31,NULL,'WAREHOUSE','EA',9999,0),
                        (507,138,201,300,301,NULL,'WAREHOUSE','EA',99999,0)
                    """);
            ItemWarehouseAvailabilityListRequest request = listRequest();
            request.setSiteCodes(Set.of("SITE", "SITE2", "UNKNOWN"));
            request.setItemCodes(Set.of("ITEM", "SECOND", "WEIGHT", "UNKNOWN"));
            ItemWarehouseAvailabilityRepo repository = repository(jdbc);
            ItemWarehouseAvailabilityListResponse response = list(repository, jdbc, 137L, request, null, false);

            assertThat(response.getTotalElements()).isEqualTo(6);
            assertThat(response.getContent()).hasSize(6).allSatisfy(row -> {
                assertThat(row.getItemId()).isNotNull();
                assertThat(row.getItemName()).isNotBlank();
                assertThat(row.getSiteId()).isIn(30L, 40L);
                assertThat(row.getSiteName()).isNotBlank();
                assertThat(row.getAvailable()).isEqualByComparingTo(row.getOnHand().subtract(row.getAllocated()));
            });
            assertThat(response.getContent())
                    .filteredOn(row -> row.getSiteId() == 30 && row.getItemId() == 20 && row.getWarehouseId() == 31)
                    .singleElement().satisfies(row -> {
                        assertThat(row.getOnHand()).isEqualByComparingTo("100");
                        assertThat(row.getAllocated()).isEqualByComparingTo("30");
                        assertThat(row.getAvailable()).isEqualByComparingTo("70");
                    });
            assertThat(response.getSummary()).hasSize(3);
            assertThat(response.getSummary())
                    .filteredOn(row -> row.getSiteId() == 30 && "EA".equals(row.getUnit()))
                    .singleElement().satisfies(total -> {
                        assertThat(total.getSiteCode()).isEqualTo("SITE");
                        assertThat(total.getSiteName()).isEqualTo("Chi nhánh");
                        assertThat(total.getOnHand()).isEqualByComparingTo("350");
                        assertThat(total.getAllocated()).isEqualByComparingTo("55");
                        assertThat(total.getAvailable()).isEqualByComparingTo("295");
                    });
            assertThat(response.getSummary()).filteredOn(row -> "KG".equals(row.getUnit()))
                    .singleElement().satisfies(total -> {
                        assertThat(total.getOnHand()).isEqualByComparingTo("10");
                        assertThat(total.getAllocated()).isEqualByComparingTo("2");
                    });
            assertThat(response.getSummary()).filteredOn(row -> row.getSiteId() == 40)
                    .singleElement().satisfies(total -> {
                        assertThat(total.getOnHand()).isEqualByComparingTo("200");
                        assertThat(total.getAllocated()).isEqualByComparingTo("50");
                        assertThat(total.getAvailable()).isEqualByComparingTo("150");
                    });

            request.setModeSum(ModeSum.SITE_ITEM);
            ItemWarehouseAvailabilityListResponse bySiteItem = list(repository, jdbc, 137L, request, null, false);
            assertThat(bySiteItem.getContent()).isEqualTo(response.getContent());
            assertThat(bySiteItem.getSummary()).filteredOn(row -> row.getSiteId() == 30 && row.getItemId() == 20)
                    .singleElement().satisfies(row -> {
                        assertThat(row.getWarehouseId()).isNull();
                        assertThat(row.getOnHand()).isEqualByComparingTo("150");
                        assertThat(row.getAvailable()).isEqualByComparingTo("115");
                    });

            request.setModeSum(ModeSum.SITE_WAREHOUSE_ITEM);
            ItemWarehouseAvailabilityListResponse byWarehouseItem = list(repository, jdbc, 137L, request, null, false);
            assertThat(byWarehouseItem.getContent()).isEqualTo(response.getContent());
            assertThat(byWarehouseItem.getSummary()).filteredOn(row -> row.getSiteId() == 30 && row.getItemId() == 20)
                    .extracting(row -> row.getWarehouseId()).containsExactly(31L, 32L);

            request.setModeSum(ModeSum.ITEM);
            assertThat(list(repository, jdbc, 137L, request, null, false).getSummary())
                    .filteredOn(row -> row.getItemId() == 20).singleElement().satisfies(row -> {
                        assertThat(row.getSiteId()).isNull();
                        assertThat(row.getOnHand()).isEqualByComparingTo("230");
                    });

            request.setModeSum(ModeSum.WAREHOUSE);
            assertThat(list(repository, jdbc, 137L, request, null, false).getSummary())
                    .filteredOn(row -> Long.valueOf(31L).equals(row.getWarehouseId()) && "EA".equals(row.getUnit()))
                    .singleElement().satisfies(row -> {
                        assertThat(row.getSiteId()).isEqualTo(30L);
                        assertThat(row.getItemId()).isNull();
                        assertThat(row.getOnHand()).isEqualByComparingTo("300");
                    });

            request.setModeSum(ModeSum.NONE);
            request.setSiteIds(Set.of(30L));
            request.setItemIds(Set.of(20L));
            request.setWarehouseIds(Set.of(32L));
            request.setWarehouseCodes(Set.of("WH2"));
            request.setLocationIds(Set.of(41L));
            request.setLocationCodes(Set.of("LOC"));
            ItemWarehouseAvailabilityListResponse filtered = list(repository, jdbc, 137L, request, null, false);
            assertThat(filtered.getSummary()).isEmpty();
            assertThat(filtered.getContent()).singleElement().satisfies(row -> {
                assertThat(row.getWarehouseCode()).isEqualTo("WH2");
                assertThat(row.getLocationCode()).isEqualTo("LOC");
            });
            request.setWarehouseIds(Set.of(31L));
            assertThat(list(repository, jdbc, 137L, request, null, false).getContent()).isEmpty();
            request.setSiteIds(null);
            request.setItemIds(null);
            request.setWarehouseIds(null);
            request.setWarehouseCodes(null);
            request.setLocationIds(null);
            request.setLocationCodes(null);
            request.setModeSum(ModeSum.SITE);

            ItemWarehouseAvailabilityListResponse foreign = list(repository, jdbc, 138L, request, null, false);
            assertThat(foreign.getContent()).singleElement().satisfies(row -> {
                assertThat(row.getItemId()).isEqualTo(201L);
                assertThat(row.getSiteId()).isEqualTo(300L);
                assertThat(row.getItemName()).isEqualTo("Hàng công ty khác");
            });
            request.setSiteCodes(Set.of("NO-MATCH"));
            assertThat(list(repository, jdbc, 137L, request, null, false).getContent()).isEmpty();
            request.setSiteCodes(Set.of("SITE"));
            request.setItemCodes(Set.of("NO-MATCH", "' OR 1=1 --"));
            ItemWarehouseAvailabilityListResponse empty = list(repository, jdbc, 137L, request, null, false);
            assertThat(empty.getTotalElements()).isZero();
            assertThat(empty.getContent()).isEmpty();
            assertThat(empty.getSummary()).isEmpty();
        });
    }

    @Test
    void listHistoricalBalanceIncludesOpeningAndUsesCurrentHoldsWithBucketFallback() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            movement(sql, 1, "2026-10-01T23:59:59.999999Z", "INCREASE", "100");
            movement(sql, 2, "2026-10-02T00:00:00Z", "DECREASE", "10");
            movement(sql, 3, "2026-10-02T00:00:00.000001Z", "INCREASE", "5.123456");
            movement(sql, 4, "2026-10-03T00:00:00Z", "INCREASE", "999");
            movement(sql, 5, "2026-10-02T12:00:00Z", "INCREASE", "999");
            sql.execute("UPDATE fixture.inv_header SET data='{\"wmsGiExecutionState\":\"RELEASED\"}'"
                    + " WHERE id=105");
            sql.execute("""
                    DELETE FROM fixture.item_warehouse WHERE id=500;
                    INSERT INTO fixture.item_warehouse_allocation(
                        id,company_id,item_id,site_id,warehouse_id,location_id,
                        location_type,type,state,remaining_quantity
                    ) VALUES (10,137,20,30,31,40,'WAREHOUSE','TRANSFER','HOLD',6)
                    """);
            ItemWarehouseAvailabilityListRequest request = listRequest();
            request.setFromDate(FROM);
            ItemWarehouseAvailabilityRepo repository = repository(jdbc);
            ItemWarehouseAvailabilityListResponse response = list(repository, jdbc, 137L, request, TO, true);

            assertThat(response.getContent()).hasSize(2)
                    .filteredOn(row -> row.getLocationId() == null).singleElement().satisfies(row -> {
                        assertThat(row.getOnHand()).isEqualByComparingTo("95.123456");
                        assertThat(row.getAllocated()).isEqualByComparingTo("30");
                        assertThat(row.getAvailable()).isEqualByComparingTo("65.123456");
                    });
            assertThat(response.getSummary()).singleElement().satisfies(total -> {
                assertThat(total.getOnHand()).isEqualByComparingTo("95.123456");
                assertThat(total.getAllocated()).isEqualByComparingTo("36");
                assertThat(total.getAvailable()).isEqualByComparingTo("59.123456");
            });
            request.setFromDate(null);
            assertThat(list(repository, jdbc, 137L, request, TO, true)).isEqualTo(response);
            assertThat(list(repository, jdbc, 137L, request, FROM.minusSeconds(1), true).getSummary())
                    .singleElement().satisfies(row -> {
                        assertThat(row.getOnHand()).isZero();
                        assertThat(row.getAvailable()).isEqualByComparingTo("-36");
                    });
        });
    }

    @Test
    void listReturnsAllSixHundredRowsInOneSelectWithoutHistoryOrPaging() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            seed(sql);
            sql.execute("""
                    INSERT INTO fixture.item(id,company_id,code,unit)
                    SELECT 1000+n,137,'ITEM-' || n,'EA' FROM generate_series(1,300) n;
                    INSERT INTO fixture.site(id,company_id,code,name) VALUES (40,137,'SITE2','Nhà máy 2');
                    INSERT INTO fixture.item_warehouse(
                        id,company_id,item_id,site_id,warehouse_id,location_type,unit,on_hand,allocated
                    )
                    SELECT 10000+n*2+s,137,1000+n,CASE WHEN s=0 THEN 30 ELSE 40 END,31,'WAREHOUSE','EA',10,3
                    FROM generate_series(1,300) n CROSS JOIN generate_series(0,1) s
                    """);
            AtomicInteger selects = new AtomicInteger();
            NamedParameterJdbcTemplate counted = new NamedParameterJdbcTemplate(
                    jdbc.getJdbcTemplate().getDataSource()) {
                @Override
                public <T> T queryForObject(String query, SqlParameterSource params, RowMapper<T> mapper) {
                    selects.incrementAndGet();
                    assertThat(query).doesNotContain("item_warehouse_history", "inv_header", "LIMIT ", "OFFSET ",
                            "UPDATE ", "DELETE ");
                    return super.queryForObject(query, params, mapper);
                }
            };
            ItemWarehouseAvailabilityRepo repository = new ItemWarehouseAvailabilityRepo(counted, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "schema",
                    ReflectionTestUtils.getField(repository(jdbc), "schema"));
            ItemWarehouseAvailabilityListRequest request = listRequest();
            request.setItemCodes(Set.copyOf(IntStream.rangeClosed(1, 300).mapToObj(n -> "ITEM-" + n).toList()));
            request.setSiteCodes(Set.of("SITE", "SITE2"));
            ItemWarehouseAvailabilityListResponse response = list(repository, jdbc, 137L, request, null, false);

            assertThat(selects).hasValue(1);
            assertThat(response.getTotalElements()).isEqualTo(600);
            assertThat(response.getContent()).hasSize(600);
            assertThat(response.getSummary()).hasSize(2).allSatisfy(total -> {
                assertThat(total.getOnHand()).isEqualByComparingTo("3000");
                assertThat(total.getAllocated()).isEqualByComparingTo("900");
                assertThat(total.getAvailable()).isEqualByComparingTo("2100");
            });
        });
    }


    /** Chạy SQL số dư thật và service thật; MD được mô phỏng từ fixture tenant tách biệt, không gọi mạng. */
    private ItemWarehouseAvailabilityListResponse list(ItemWarehouseAvailabilityRepo repository,
            NamedParameterJdbcTemplate jdbc, Long cid, ItemWarehouseAvailabilityListRequest input,
            Instant toDate, boolean historical) {
        MdInventoryCatalog md = mock(MdInventoryCatalog.class);
        when(md.itemsByCodes(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "item", cid, "code",
                call.getArgument(1), ItemDTO.class, ItemDTO::getCode));
        when(md.itemsByIds(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "item", cid, "id",
                call.getArgument(1), ItemDTO.class, ItemDTO::getId));
        when(md.sitesByCodes(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "site", cid, "code",
                call.getArgument(1), SiteDTO.class, SiteDTO::getCode));
        when(md.sitesByIds(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "site", cid, "id",
                call.getArgument(1), SiteDTO.class, SiteDTO::getId));
        when(md.warehousesByCodes(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "warehouse", cid, "code",
                call.getArgument(1), WarehouseDTO.class, WarehouseDTO::getCode));
        when(md.warehousesByIds(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "warehouse", cid, "id",
                call.getArgument(1), WarehouseDTO.class, WarehouseDTO::getId));
        when(md.physicalLocationsByCodes(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "warehouse_location", cid, "code",
                call.getArgument(1), WarehouseLocationDTO.class, WarehouseLocationDTO::getCode));
        when(md.locationsByIds(any(), anySet())).thenAnswer(call -> mdRows(jdbc, "warehouse_location", cid, "id",
                call.getArgument(1), WarehouseLocationDTO.class, WarehouseLocationDTO::getId));
        ItemWarehouseAvailabilityListRequest request = new ItemWarehouseAvailabilityListRequest();
        BeanUtils.copyProperties(input, request);
        request.setToDate(historical ? toDate : null);
        if (!historical) {
            request.setFromDate(null);
        }
        return new ItemWarehouseAvailabilityService(repository, md).list(RequestContext.of(cid, "postgres-fixture"), request);
    }

    /** Table/column chỉ từ các lời gọi cố định; selectors và tenant luôn bind. Đây là stub nguồn MD trong test. */
    private <K, T> Map<K, T> mdRows(NamedParameterJdbcTemplate jdbc, String table, Long cid,
            String column, Set<?> keys, Class<T> type, Function<T, K> key) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        List<T> rows = jdbc.query("SELECT * FROM scm_inv_service." + table
                        + " WHERE company_id=:cid AND " + column + " IN (:keys)",
                Map.of("cid", cid, "keys", keys), BeanPropertyRowMapper.newInstance(type));
        return rows.stream().collect(Collectors.toMap(key, Function.identity()));
    }

    private ItemWarehouseAvailabilityListRequest listRequest() {
        ItemWarehouseAvailabilityListRequest request = new ItemWarehouseAvailabilityListRequest();
        request.setItemCodes(Set.of("ITEM"));
        request.setSiteCodes(Set.of("SITE"));
        return request;
    }

    private ItemWarehouseAvailabilityRequest request() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        request.setItemIds(Set.of(20L));

        return request;
    }

    private ItemWarehouseAvailabilityRepo repository(NamedParameterJdbcTemplate fixture) {
        String qualified = fixture.queryForObject("SELECT tableoid::regclass::text FROM scm_inv_service.item LIMIT 1",
                Map.of(), String.class);
        ItemWarehouseAvailabilityRepo repository = new ItemWarehouseAvailabilityRepo(
                new NamedParameterJdbcTemplate(fixture.getJdbcTemplate().getDataSource()), new ObjectMapper());
        ReflectionTestUtils.setField(repository, "schema", qualified.substring(0, qualified.indexOf('.')));

        return repository;
    }

    private void seed(Statement sql) throws Exception {
        sql.execute("""
                ALTER TABLE fixture.item_warehouse_allocation
                    ADD COLUMN header_id BIGINT,
                    ADD COLUMN transaction_id BIGINT,
                    ADD COLUMN reserved_quantity NUMERIC,
                    ADD COLUMN executed_quantity NUMERIC
                """);
        sql.execute("UPDATE fixture.item SET name = 'Hàng kiểm thử' WHERE id = 20");
        sql.execute("INSERT INTO fixture.site (id, company_id, code, name) VALUES (30, 137, 'SITE', 'Chi nhánh')");
        sql.execute("INSERT INTO fixture.warehouse (id, company_id, code, name) VALUES (31, 137, 'WH', 'Kho')");
        sql.execute("""
                INSERT INTO fixture.item_warehouse (
                    id, company_id, item_id, site_id, warehouse_id, location_type, unit, on_hand, allocated, available
                ) VALUES (500, 137, 20, 30, 31, 'WAREHOUSE', 'EA', 100, 30, 70)
                """);

        // SO còn giữ 20, GI con còn 6, REQ_GI còn 4; các dòng nhả/hủy/inactive/khác tenant không được cộng.
        sql.execute("""
                INSERT INTO fixture.item_warehouse_allocation (
                    id, company_id, item_warehouse_id, item_id, site_id, warehouse_id, location_type,
                    type, header_id, transaction_id, ref_id, state,
                    reserved_quantity, executed_quantity, remaining_quantity, status
                ) VALUES
                    (1, 137, 500, 20, 30, 31, 'WAREHOUSE', 'SO', 1, 11, NULL, 'HOLD', 30, 10, 20, 1),
                    (2, 137, 500, 20, 30, 31, 'WAREHOUSE', 'GI', 2, 22, 1, 'CONFIRMED', 10, 4, 6, 1),
                    (3, 137, 500, 20, 30, 31, 'WAREHOUSE', 'REQ_GI', 3, 33, NULL, 'HOLD', 4, 0, 4, 1),
                    (4, 137, 500, 20, 30, 31, 'WAREHOUSE', 'SO', 4, 44, NULL, 'RELEASED', 100, 0, 100, 1),
                    (5, 137, 500, 20, 30, 31, 'WAREHOUSE', 'SO', 5, 55, NULL, 'CANCELLED', 100, 0, 100, 1),
                    (6, 137, 500, 20, 30, 31, 'WAREHOUSE', 'SO', 6, 66, NULL, 'HOLD', 100, 0, 100, 0),
                    (7, 138, 500, 20, 30, 31, 'WAREHOUSE', 'SO', 7, 77, NULL, 'HOLD', 100, 0, 100, 1),
                    (8, 137, 500, 20, 30, 31, 'WAREHOUSE', 'SO', 8, 88, NULL, 'CONFIRMED', 100, 100, 0, 1)
                """);
    }

    private void movement(Statement sql, long id, String date, String command, String quantity) throws Exception {
        sql.execute("INSERT INTO fixture.inv_header (id, company_id, code, trans_date) VALUES ("
                + (100 + id) + ", 137, 'DOC-" + id + "', '" + date + "')");

        // Snapshot cố tình sai để chứng minh query chỉ cộng movement quantity/command.
        sql.execute("""
                INSERT INTO fixture.item_warehouse_history (
                    id, company_id, item_warehouse_id, item_id, site_id, warehouse_id, location_type,
                    unit, inv_header_id, trans_date, command, quantity, on_hand, available
                ) VALUES (
                """
                + id + ", 137, 500, 20, 30, 31, 'WAREHOUSE', 'EA', " + (100 + id)
                + ", '" + date + "', '" + command + "', " + quantity + ", 99999, 88888)");
    }
}
