package com.xdp.inv.repository;

import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:inv_transaction_dto_projection;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false",
        "TZ=Asia/Ho_Chi_Minh"
})
class InvTransactionDtoProjectionJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE,
                    classes = {
                            InvTransactionRepo.class,
                            LotTransactionRepo.class,
                            ItemRepo.class,
                            SiteRepo.class,
                            WarehouseRepo.class
                    }
            ),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!InvTransactionRepo|LotTransactionRepo|ItemRepo|SiteRepo|WarehouseRepo).*"
            )
    )
    static class TestApplication {
    }

    @Autowired
    InvTransactionRepo transactionRepo;

    @Autowired
    LotTransactionRepo lotTransactionRepo;

    @Autowired
    ItemRepo itemRepo;

    @Autowired
    SiteRepo siteRepo;

    @Autowired
    WarehouseRepo warehouseRepo;

    @Autowired
    TestEntityManager entityManager;

    @Test
    void jpqlInterfaceProjectionsAndDtoMappersKeepCostVariance() {
        seedTransaction();

        List<ItemTransactionResponse> byHeader;
        try (var rows = transactionRepo.getByInvHeader(1L, 50L)) {
            byHeader = rows.toList();
        }
        assertProjectionAndMappers(byHeader);

        List<ItemTransactionResponse> byHeaders;
        try (var rows = transactionRepo.getByHeaders(1L, Set.of(50L))) {
            byHeaders = rows.toList();
        }
        assertProjectionAndMappers(byHeaders);
    }

    @Test
    void jpqlConstructorProjectionKeepsLotStandardCostSnapshot() {
        seedTransaction();
        lotTransactionRepo.saveAndFlush(LotTransaction.builder()
                .id(70L).companyId(1L).invHeaderId(50L).invTransactionId(60L)
                .itemId(40L).siteId(10L).warehouseId(20L)
                .quantity(new BigDecimal("2")).unit("EA")
                .unitCost(new BigDecimal("15")).standardCost(new BigDecimal("8.5"))
                .unitCostAtTime(new BigDecimal("12.75"))
                .build());

        List<LotTransactionDTO> rows;
        try (var stream = lotTransactionRepo.getLotTransactionBy(1L, 50L)) {
            rows = stream.toList();
        }

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getStandardCost()).isEqualByComparingTo("8.5");
        assertThat(rows.getFirst().getUnitCostAtTime()).isEqualByComparingTo("12.75");
    }

    @Test
    void invTransactionConstructorProjectionHydratesCompleteSourceAndTargetStorage() {
        seedTransferTransaction();

        List<InvTransactionDTO> rows;
        try (var stream = transactionRepo.findTransferByHeaderIds(
                1L, Set.of(150L), "TRANSFER")) {
            rows = stream.toList();
        }

        assertThat(rows).hasSize(1);
        InvTransactionDTO row = rows.getFirst();
        assertThat(row.getItemCode()).isEqualTo("ITEM-TRANSFER");
        assertThat(row.getItemName()).isEqualTo("Transfer item");
        assertThat(row.getSiteCode()).isEqualTo("SITE-SOURCE");
        assertThat(row.getSiteName()).isEqualTo("Source site");
        assertThat(row.getWarehouseCode()).isEqualTo("WH-SOURCE");
        assertThat(row.getWarehouseName()).isEqualTo("Source warehouse");
        assertThat(row.getLocationCode()).isEqualTo("LOC-SOURCE");
        assertThat(row.getLocationName()).isEqualTo("Source location");
        assertThat(row.getToSiteCode()).isEqualTo("SITE-TARGET");
        assertThat(row.getToSiteName()).isEqualTo("Target site");
        assertThat(row.getToWarehouseCode()).isEqualTo("WH-TARGET");
        assertThat(row.getToWarehouseName()).isEqualTo("Target warehouse");
        assertThat(row.getToLocationCode()).isEqualTo("LOC-TARGET");
        assertThat(row.getToLocationName()).isEqualTo("Target location");
        assertThat(row.getLotCode()).isEqualTo("LOT-TRANSFER");
    }

    private void assertProjectionAndMappers(List<ItemTransactionResponse> rows) {
        assertThat(rows).hasSize(1);
        ItemTransactionResponse projection = rows.getFirst();
        assertThat(projection.getCostVarianceAmount()).isEqualByComparingTo("4.5");

        ItemTransactionResponseDTO response = ItemTransactionResponseDTO.of(projection);
        assertThat(response.getCostVarianceAmount()).isEqualByComparingTo("4.5");

        assertThat(InvHeaderBatch.of(projection).getCostVarianceAmount())
                .isEqualByComparingTo("4.5");
    }

    private void seedTransaction() {
        siteRepo.save(Site.builder()
                .id(10L).companyId(1L).code("SITE-01").name("Site 01").build());
        warehouseRepo.save(Warehouse.builder()
                .id(20L).companyId(1L).siteId(10L).code("WH-01").name("Warehouse 01").build());
        itemRepo.save(Item.builder()
                .id(40L).companyId(1L).code("ITEM-01").name("Item 01")
                .unit("EA").pricingMethod("MANUAL_SPECIFIC_COST").build());
        transactionRepo.saveAndFlush(InvTransaction.builder()
                .id(60L).companyId(1L).invHeaderId(50L).itemId(40L)
                .siteId(10L).warehouseId(20L).quantity(new BigDecimal("2"))
                .unit("EA").unitCost(new BigDecimal("15"))
                .totalAmount(new BigDecimal("30"))
                .costVarianceAmount(new BigDecimal("4.5"))
                .build());
    }

    private void seedTransferTransaction() {
        Instant now = Instant.parse("2026-08-26T00:00:00Z");
        entityManager.persist(Site.builder()
                .id(110L).companyId(1L).code("SITE-SOURCE").name("Source site").build());
        entityManager.persist(Site.builder()
                .id(111L).companyId(1L).code("SITE-TARGET").name("Target site").build());
        entityManager.persist(Warehouse.builder()
                .id(120L).companyId(1L).siteId(110L)
                .code("WH-SOURCE").name("Source warehouse").build());
        entityManager.persist(Warehouse.builder()
                .id(121L).companyId(1L).siteId(111L)
                .code("WH-TARGET").name("Target warehouse").build());
        entityManager.persist(WarehouseLocation.builder()
                .id(130L).companyId(1L).warehouseId(120L)
                .code("LOC-SOURCE").name("Source location").build());
        entityManager.persist(WarehouseLocation.builder()
                .id(131L).companyId(1L).warehouseId(121L)
                .code("LOC-TARGET").name("Target location").build());
        entityManager.persist(Item.builder()
                .id(140L).companyId(1L).code("ITEM-TRANSFER").name("Transfer item")
                .unit("EA").pricingMethod("LOT").stock(true).build());
        entityManager.persist(InvHeader.builder()
                .id(150L).companyId(1L).code("TRANSFER-001")
                .transCode("TRANSFER").transType("TRANSFER").transaction("TRANSFER")
                .type("TRANSFER").transDate(now).documentDate(now).currency("VND")
                .status(1).build());
        entityManager.persist(LotMaster.builder()
                .id(160L).companyId(1L).code("LOT-TRANSFER")
                .itemId(140L).siteId(110L).warehouseId(120L).locationId(130L)
                .unit("EA").quantity(BigDecimal.TEN).available(BigDecimal.TEN)
                .status(1).build());
        entityManager.persist(InvTransaction.builder()
                .id(170L).companyId(1L).invHeaderId(150L).lotId(160L).itemId(140L)
                .siteId(110L).warehouseId(120L).locationId(130L)
                .toSiteId(111L).toWarehouseId(121L).toLocationId(131L)
                .quantity(BigDecimal.ONE).unit("EA").unitCost(BigDecimal.TEN)
                .totalAmount(BigDecimal.TEN).status(1).build());
        entityManager.flush();
    }
}
