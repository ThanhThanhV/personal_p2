package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.dto.projection.ItemLocationHistoryViewProjection;
import com.xdp.inv.dto.projection.ItemLocationViewProjection;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:item_location_query;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // H2 in-memory starts empty; create only, never issue DROP at startup/shutdown.
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Ho_Chi_Minh",
        "spring.flyway.enabled=false",
        "TZ=Asia/Ho_Chi_Minh"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class ItemLocationQueryJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE,
                    classes = {
                            ItemLocationRepo.class,
                            ItemLocationHistoryRepo.class,
                            SiteRepo.class,
                            WarehouseRepo.class,
                            WarehouseLocationRepo.class,
                            ItemRepo.class,
                            LotMasterRepo.class
                    }
            ),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!ItemLocationRepo|ItemLocationHistoryRepo|SiteRepo|WarehouseRepo|WarehouseLocationRepo|ItemRepo|LotMasterRepo).*"
            )
    )
    static class TestApplication {
    }

    @Autowired
    private ItemLocationRepo itemLocationRepo;

    @Autowired
    private ItemLocationHistoryRepo historyRepo;

    @Autowired
    private SiteRepo siteRepo;

    @Autowired
    private WarehouseRepo warehouseRepo;

    @Autowired
    private WarehouseLocationRepo locationRepo;

    @Autowired
    private ItemRepo itemRepo;

    @Autowired
    private LotMasterRepo lotRepo;

    @Test
    void searchViewAndHistoryQueriesRunAgainstJpa() {
        seedMasterAndStock();

        Page<ItemLocationViewProjection> stockPage = itemLocationRepo.searchView(
                1L, "BIN-A01",
                Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L),
                Set.of(-1L), Set.of(-1L),
                Set.of("#"), Set.of("#"), Set.of("#"), Set.of("#"),
                Set.of("#"), Set.of("#"), Set.of("#"), Set.of(-1),
                true, true, PageRequest.of(0, 20)
        );

        assertThat(stockPage.getTotalElements()).isEqualTo(1);
        assertThat(stockPage.getContent().getFirst().getLocationCode())
                .isEqualTo("BIN-A01");
        assertThat(stockPage.getContent().getFirst().getItemCode())
                .isEqualTo("ITEM-001");

        Page<ItemLocationHistoryViewProjection> historyPage = historyRepo.searchView(
                1L, "GR-001",
                Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L),
                Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L),
                Set.of("#"), Set.of("#"), Set.of("#"), Set.of("#"),
                Set.of("#"), Set.of("#"), Set.of("#"), Set.of("#"),
                false, Instant.EPOCH, false, Instant.EPOCH,
                false, false, Set.of(-1), PageRequest.of(0, 20)
        );

        assertThat(historyPage.getTotalElements()).isEqualTo(1);
        assertThat(historyPage.getContent().getFirst().getSignedQuantity())
                .isEqualByComparingTo("10");
    }

    @Test
    void searchQueriesBindRealFiltersAndExecuteCountQuery() {
        seedMasterAndStock();

        Page<ItemLocationViewProjection> stockPage = itemLocationRepo.searchView(
                1L, "item-001",
                Set.of(60L), Set.of(10L), Set.of(20L), Set.of(30L),
                Set.of(40L), Set.of(50L),
                Set.of("SITE-HCM"), Set.of("WH-01"), Set.of("BIN-A01"),
                Set.of("ITEM-001"), Set.of("LOT-001"), Set.of("BIN"),
                Set.of("EA"), Set.of(1), false, false, PageRequest.of(0, 1)
        );

        assertThat(stockPage.getTotalElements()).isEqualTo(1);
        assertThat(stockPage.getTotalPages()).isEqualTo(1);

        Page<ItemLocationHistoryViewProjection> historyPage = historyRepo.searchView(
                1L, "gr-001",
                Set.of(-1L), Set.of(60L), Set.of(10L), Set.of(20L),
                Set.of(30L), Set.of(40L), Set.of(50L), Set.of(-1L), Set.of(-1L),
                Set.of("SITE-HCM"), Set.of("WH-01"), Set.of("BIN-A01"),
                Set.of("ITEM-001"), Set.of("LOT-001"), Set.of("GR"),
                Set.of("INCREASE"), Set.of("#"),
                true, Instant.now().minusSeconds(60),
                true, Instant.now().plusSeconds(60),
                true, false, Set.of(1), PageRequest.of(0, 1)
        );

        assertThat(historyPage.getTotalElements()).isEqualTo(1);
        assertThat(historyPage.getTotalPages()).isEqualTo(1);
    }

    private void seedMasterAndStock() {
        siteRepo.save(Site.builder()
                .id(10L).companyId(1L).code("SITE-HCM").name("HCM").build());
        warehouseRepo.save(Warehouse.builder()
                .id(20L).companyId(1L).siteId(10L).code("WH-01").name("Kho 01").build());
        locationRepo.save(WarehouseLocation.builder()
                .id(30L).companyId(1L).warehouseId(20L).code("BIN-A01")
                .name("Kệ A01").type("BIN").pathCode("WH-01/BIN-A01").build());
        itemRepo.save(Item.builder()
                .id(40L).companyId(1L).code("ITEM-001").sku("SKU-001")
                .name("Hàng 001").build());
        lotRepo.save(LotMaster.builder()
                .id(50L).companyId(1L).siteId(10L).warehouseId(20L)
                .locationId(30L).itemId(40L).code("LOT-001").unit("EA")
                .build());

        itemLocationRepo.save(ItemLocation.builder()
                .id(60L).companyId(1L).siteId(10L).warehouseId(20L)
                .locationId(30L).itemId(40L).lotId(50L).locationType("BIN")
                .unit("EA").onHand(new BigDecimal("10")).allocated(BigDecimal.ZERO)
                .available(new BigDecimal("10")).status(1).build());
        historyRepo.save(ItemLocationHistory.builder()
                .companyId(1L).itemLocationId(60L).siteId(10L)
                .warehouseId(20L).locationId(30L).itemId(40L).lotId(50L)
                .transType("GR").unit("EA").transDate(Instant.now())
                .quantity(new BigDecimal("10")).onHand(new BigDecimal("10"))
                .allocated(BigDecimal.ZERO).available(new BigDecimal("10"))
                .command("INCREASE").refHeaderCode("GR-001").cancelled(false)
                .status(1).build());
    }
}
