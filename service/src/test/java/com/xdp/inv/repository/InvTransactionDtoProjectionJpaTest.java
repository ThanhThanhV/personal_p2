package com.xdp.inv.repository;

import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:inv_transaction_dto_projection;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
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
}
