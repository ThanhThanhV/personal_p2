package com.xdp.inv.wms.request.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import jakarta.persistence.EntityManager;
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
        "spring.datasource.url=jdbc:h2:mem:req_transfer_query;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service_h2",
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class WmsRequestHeaderTransferQueryJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = {WmsRequestHeader.class, WmsRequestLine.class,
            WmsRequestFulfillment.class, InvHeader.class})
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.wms.request.repository",
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                    classes = WmsRequestHeaderRepo.class),
            excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.wms\\.request\\.repository\\.(?!WmsRequestHeaderRepo).*"))
    static class TestApplication {
    }

    @Autowired EntityManager entityManager;
    @Autowired WmsRequestHeaderRepo repo;

    @Test
    void availableTransferQuerySubtractsOnlyActiveTransferClaimsInSameTenant() {
        long[] requestA = persistRequest(1L, 10L, "REQ-TRANSFER-A", "10");
        persistClaim(1L, 20L, requestA[0], requestA[1], "TRANSFER", "CLAIMED", "10");
        long[] requestB = persistRequest(1L, 30L, "REQ-TRANSFER-B", "10");
        persistClaim(1L, 40L, requestB[0], requestB[1], "TRANSFER", "PICKED", "4");
        persistClaim(2L, 50L, requestB[0], requestB[1], "TRANSFER", "CLAIMED", "6");
        entityManager.flush();

        var page = repo.searchAvailableTransfer(1L, "#", "REQ-TRANSFER", Set.of("#"),
                1, "IN_PROGRESS", new BigDecimal("0.0001"), PageRequest.of(0, 20));

        assertThat(page.getContent()).extracting(WmsRequestHeader::getCode)
                .containsExactly("REQ-TRANSFER-B");
    }

    private long[] persistRequest(Long companyId, Long headerId, String code, String quantity) {
        entityManager.persist(WmsRequestHeader.builder()
                .id(headerId).companyId(companyId).code(code).type("REQ-TRANSFER")
                .mode("DIRECT").status(1).state("IN_PROGRESS")
                .createDate(Instant.parse("2026-09-30T00:00:00Z")).build());
        entityManager.flush();
        WmsRequestLine line = WmsRequestLine.builder()
                .companyId(companyId).headerId(headerId).headerCode(code)
                .itemId(100L).siteId(200L).warehouseId(300L)
                .reqQuantity(new BigDecimal(quantity)).executedQuantity(BigDecimal.ZERO)
                .cancelledQuantity(BigDecimal.ZERO).unit("EA").status(1).build();
        entityManager.persist(line);
        entityManager.flush();
        return new long[]{headerId, line.getId()};
    }

    private void persistClaim(Long companyId, Long id, Long headerId, Long lineId,
                              String documentType, String state, String quantity) {
        entityManager.persist(WmsRequestFulfillment.builder()
                .id(id).companyId(companyId).requestHeaderId(headerId).requestLineId(lineId)
                .requestAllocationId(id + 1000).documentType(documentType)
                .claimedQuantity(new BigDecimal(quantity)).pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO).transferredQuantity(BigDecimal.ZERO)
                .varianceQuantity(BigDecimal.ZERO).state(state).status(1).build());
    }
}
