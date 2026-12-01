package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.request.StockLimitAvailabilityRequest;
import com.xdp.inv.dto.response.StockLimitAvailabilityRow;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.service.stock.StockLimitAvailabilityService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;

import static com.xdp.inv.migrate.service.inventory.AvailabilityPostgresFixture.runFixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class StockLimitAvailabilityPostgresTest {
    @Test
    void warehouseAndItemOnlyReturnCurrentOrPeriodEndStockWithCurrentItemLimits() throws Exception {
        runFixture((sql, jdbc, schema) -> {
            sql.execute("""
                    INSERT INTO fixture.item_warehouse
                    (id,company_id,item_id,site_id,warehouse_id,location_type,unit,on_hand,allocated)
                    VALUES (1,137,20,30,31,'WAREHOUSE','EA',500,30),
                           (2,137,20,40,41,'WAREHOUSE','EA',999,0),
                           (3,138,20,30,31,'WAREHOUSE','EA',888,0)
                    """);
            sql.execute("""
                    INSERT INTO fixture.inv_header(id,company_id,status) VALUES (100,137,1),(101,138,1)
                    """);
            sql.execute("""
                    INSERT INTO fixture.item_warehouse_history
                    (id,company_id,item_id,site_id,warehouse_id,location_type,unit,inv_header_id,
                     trans_date,command,quantity,on_hand)
                    VALUES (1,137,20,30,31,'WAREHOUSE','EA',100,'2026-10-01T00:00:00+07','INCREASE',100,9999),
                           (2,137,20,30,31,'WAREHOUSE','EA',100,'2026-11-01T00:00:00+07','INCREASE',30,9999),
                           (3,137,20,30,31,'WAREHOUSE','EA',100,'2026-11-30T23:59:59+07','DECREASE',20,9999),
                           (4,137,20,30,31,'WAREHOUSE','EA',100,'2026-12-01T00:00:00+07','INCREASE',400,9999),
                           (5,137,20,40,41,'WAREHOUSE','EA',100,'2026-11-15T00:00:00+07','INCREASE',999,9999),
                           (6,138,20,30,31,'WAREHOUSE','EA',101,'2026-11-15T00:00:00+07','INCREASE',888,9999)
                    """);
            ItemWarehouseAvailabilityRepo repository = new ItemWarehouseAvailabilityRepo(jdbc, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "schema", schema);
            RequestContext context = RequestContext.of(137L, "stock-limit-test");
            MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
            when(catalog.itemsByCodes(context, Set.of("ITEM"))).thenReturn(Map.of("ITEM",
                    ItemDTO.builder().id(20L).code("ITEM").unit("EA").minOnHand(80).maxOnHand(200).build()));
            when(catalog.warehousesByCodes(context, Set.of("WH"))).thenReturn(Map.of("WH",
                    WarehouseDTO.builder().id(31L).code("WH").build()));
            StockLimitAvailabilityService service = new StockLimitAvailabilityService(repository, catalog);
            StockLimitAvailabilityRequest request = new StockLimitAvailabilityRequest();
            request.setItemCodes(Set.of("ITEM"));
            request.setWarehouseCodes(Set.of("WH"));
            assertThat(service.search(context, request)).singleElement()
                    .satisfies(row -> assertThat(row.getOnHand()).isEqualByComparingTo("500"));

            request.setFromDate(Instant.parse("2026-11-01T00:00:00+07:00"));
            request.setToDate(Instant.parse("2026-12-01T00:00:00+07:00"));
            List<StockLimitAvailabilityRow> rows = service.search(context, request);
            assertThat(rows).hasSize(1);
            StockLimitAvailabilityRow row = rows.getFirst();
            assertThat(row.getOnHand()).isEqualByComparingTo("110");
            assertThat(row.getAllocated()).isEqualByComparingTo("30");
            assertThat(row.getAvailable()).isEqualByComparingTo("80");
            assertThat(row.getMinOnHand()).isEqualTo(80);
            assertThat(row.getMaxOnHand()).isEqualTo(200);
            assertThat(row.getWarehouseCode()).isEqualTo("WH");

            request.setFromDate(null);
            assertThat(service.search(context, request).getFirst().getOnHand()).isEqualByComparingTo("110");
            request.setToDate(Instant.parse("2026-09-01T00:00:00+07:00"));
            assertThat(service.search(context, request).getFirst().getOnHand()).isZero();

            when(catalog.itemsByCodes(context, Set.of("ITEM"))).thenReturn(Map.of("ITEM",
                    ItemDTO.builder().id(20L).code("ITEM").unit("EA").build()));
            assertThat(service.search(context, request).getFirst().getMinOnHand()).isNull();
        });
    }
}
