package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.PrdInvRef;
import com.xdp.inv.service.PrdMatCommitmentQueryService;
import com.xdp.inv.service.PrdProdCommitmentQueryService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.PrdProdCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdMatCommitmentSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdProdCommitmentSearch;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:prd_mat_commitment;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false",
        "TZ=Asia/Ho_Chi_Minh"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class PrdMatCommitmentRepoJpaTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long ORDER_ID = 9001L;
    private static final Long ITEM_ID = 8001L;

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE,
                    classes = {InvTransactionRepo.class, PrdInvRefRepo.class}),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!InvTransactionRepo|PrdInvRefRepo).*"))
    static class TestApplication {
    }

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private InvTransactionRepo repository;

    @Autowired
    private PrdInvRefRepo prdInvRefRepo;

    private PrdMatCommitmentDTO materialCommitment(Long excludeHeaderId) {
        return new PrdMatCommitmentQueryService(repository, prdInvRefRepo).summarize(
                RequestContext.of(COMPANY_ID, "tester"),
                PrdMatCommitmentSearch.builder()
                        .prdOrdIds(List.of(ORDER_ID))
                        .excludeHeaderId(excludeHeaderId)
                        .build()).getFirst();
    }

    private PrdProdCommitmentDTO productCommitment(Long excludeHeaderId) {
        return new PrdProdCommitmentQueryService(repository, prdInvRefRepo).summarize(
                RequestContext.of(COMPANY_ID, "tester"),
                PrdProdCommitmentSearch.builder()
                        .prdOrdIds(List.of(ORDER_ID))
                        .excludeHeaderId(excludeHeaderId)
                        .build()).getFirst();
    }

    @Test
    void separatesIssueAndReturnCommitmentsWhenCalculatingRemainingQuantity() {
        persistMaterialDocument(101L, "GI-MATERIAL", 1, "10");
        persistMaterialDocument(102L, "GR-MATERIAL", 1, "3");
        persistMaterialDocument(103L, "GI-MATERIAL", 5, "2");
        persistMaterialDocument(104L, "GR-MATERIAL", 2, "1");
        entityManager.flush();
        entityManager.clear();

        PrdMatCommitmentDTO result = materialCommitment(null);

        assertThat(result.getIssuedQuantity()).isEqualByComparingTo("10");
        assertThat(result.getReturnedQuantity()).isEqualByComparingTo("3");
        assertThat(result.getReservedQuantity()).isEqualByComparingTo("2");
        assertThat(result.getReturnReservedQuantity()).isEqualByComparingTo("1");
    }

    @Test
    void excludesCurrentHeaderWhenDocumentIsSavedAgain() {
        persistMaterialDocument(201L, "GI-MATERIAL", 5, "4");
        persistMaterialDocument(202L, "GI-MATERIAL", 5, "3");
        entityManager.flush();
        entityManager.clear();

        PrdMatCommitmentDTO result = materialCommitment(201L);

        assertThat(result.getReservedQuantity()).isEqualByComparingTo("3");
    }

    @Test
    void rejectedAndCancelledDocumentsReleaseIssueAndReturnQuantities() {
        persistMaterialDocument(301L, "GI-MATERIAL", 3, "4", true);
        persistMaterialDocument(302L, "GI-MATERIAL", 4, "5", true);
        persistMaterialDocument(303L, "GR-MATERIAL", 3, "2", true);
        persistMaterialDocument(304L, "GR-MATERIAL", 4, "3", true);
        entityManager.flush();
        entityManager.clear();

        List<PrdMatCommitmentDTO> results = new PrdMatCommitmentQueryService(repository, prdInvRefRepo)
                .summarize(RequestContext.of(COMPANY_ID, "tester"),
                        PrdMatCommitmentSearch.builder().prdOrdIds(List.of(ORDER_ID)).build());

        assertThat(results).isEmpty();
    }

    @Test
    void approvedDocumentCancelReversesPostedIssueAndReturnQuantities() {
        persistMaterialDocument(401L, "GI-MATERIAL", 1, "10", true, null);
        persistMaterialDocument(402L, "GI-MATERIAL", 1, "10", false, "DOCUMENT-CANCEL");
        persistMaterialDocument(403L, "GR-MATERIAL", 1, "3", true, null);
        persistMaterialDocument(404L, "GR-MATERIAL", 1, "3", false, "DOCUMENT-CANCEL");
        entityManager.flush();
        entityManager.clear();

        PrdMatCommitmentDTO result = materialCommitment(null);

        assertThat(result.getIssuedQuantity()).isEqualByComparingTo("0");
        assertThat(result.getReturnedQuantity()).isEqualByComparingTo("0");
    }

    @Test
    void summarizesGrProdReservationsReceiptsAndApprovedCancellation() {
        persistMaterialDocument(501L, "GR-PROD", 5, "2");
        persistMaterialDocument(502L, "GR-PROD", 2, "3");
        persistMaterialDocument(503L, "GR-PROD", 1, "7", true, null);
        persistMaterialDocument(504L, "GR-PROD", 1, "2", false, "DOCUMENT-CANCEL");
        persistMaterialDocument(505L, "GR-PROD", 3, "9");
        entityManager.flush();
        entityManager.clear();

        PrdProdCommitmentDTO result = productCommitment(null);

        assertThat(result.getReservedQuantity()).isEqualByComparingTo("5");
        assertThat(result.getReceivedQuantity()).isEqualByComparingTo("5");
    }

    @Test
    void excludesCurrentGrProdHeaderWhenRevalidating() {
        persistMaterialDocument(601L, "GR-PROD", 5, "4");
        persistMaterialDocument(602L, "GR-PROD", 1, "3");
        entityManager.flush();
        entityManager.clear();

        PrdProdCommitmentDTO result = productCommitment(601L);

        assertThat(result.getReservedQuantity()).isEqualByComparingTo("0");
        assertThat(result.getReceivedQuantity()).isEqualByComparingTo("3");
    }

    @Test
    void readsGrProdAtTransactionLevelUsingBaseQuantityAndProductionOrderSnapshot() {
        persistMaterialDocument(701L, "GR-PROD", 1, "2.5");
        entityManager.flush();
        entityManager.clear();

        List<PrdProdReceiptLineDTO> results = prdInvRefRepo.findProductReceiptLines(
                COMPANY_ID,
                Instant.parse("2026-09-23T00:00:00Z"),
                Instant.parse("2026-09-25T00:00:00Z"),
                ITEM_ID);

        assertThat(results).singleElement().satisfies(result -> {
            assertThat(result.getGrCode()).isEqualTo("GR-PROD-701");
            assertThat(result.getPrdOrdId()).isEqualTo(ORDER_ID);
            assertThat(result.getPrdOrdCode()).isEqualTo("LSX-9001");
            assertThat(result.getQuantity()).isEqualByComparingTo("2.5");
            assertThat(result.getUnit()).isEqualTo("EA");
        });
    }

    private void persistMaterialDocument(
            Long headerId,
            String transType,
            Integer status,
            String baseQuantity
    ) {
        persistMaterialDocument(headerId, transType, status, baseQuantity, false);
    }

    private void persistMaterialDocument(
            Long headerId,
            String transType,
            Integer status,
            String baseQuantity,
            boolean canceled
    ) {
        persistMaterialDocument(headerId, transType, status, baseQuantity, canceled, null);
    }

    private void persistMaterialDocument(
            Long headerId,
            String transType,
            Integer status,
            String baseQuantity,
            boolean canceled,
            String refType
    ) {
        Instant date = Instant.parse("2026-09-24T00:00:00Z");
        entityManager.persist(InvHeader.builder()
                .id(headerId)
                .companyId(COMPANY_ID)
                .code(transType + "-" + headerId)
                .transCode(transType)
                .transType(transType)
                .transaction(transType.startsWith("GI") ? "GI" : "GR")
                .type(transType.startsWith("GI") ? "OUT" : "IN")
                .transDate(date)
                .documentDate(date)
                .currency("VND")
                .exchangeRate(BigDecimal.ONE)
                .refType(refType)
                .status(status)
                .canceled(canceled)
                .build());
        entityManager.persist(InvTransaction.builder()
                .id(headerId + 10_000L)
                .companyId(COMPANY_ID)
                .invHeaderId(headerId)
                .itemId(ITEM_ID)
                .siteId(1L)
                .warehouseId(2L)
                .prdOrdId(ORDER_ID)
                .prdOrdCode("LSX-9001")
                .quantity(new BigDecimal(baseQuantity))
                .unit("EA")
                .baseQuantity(new BigDecimal(baseQuantity))
                .unitBase("EA")
                .status(1)
                .build());
        if (status == 1) {
            boolean reversal = "DOCUMENT-CANCEL".equals(refType);
            entityManager.persist(PrdInvRef.builder()
                    .id(headerId + 10_000L)
                    .companyId(COMPANY_ID)
                    .prdOrdId(ORDER_ID)
                    .prdOrdCode("LSX-9001")
                    .invHeaderId(headerId)
                    .invHeaderCode(transType + "-" + headerId)
                    .invTransactionId(headerId + 10_000L)
                    .transType(transType)
                    .flowType(transType.equals("GI-MATERIAL")
                            ? PrdInvRef.MATERIAL_ISSUE
                            : transType.equals("GR-MATERIAL")
                            ? PrdInvRef.MATERIAL_RETURN : PrdInvRef.PRODUCT_RECEIPT)
                    .refType(refType)
                    .itemId(ITEM_ID)
                    .quantity(new BigDecimal(baseQuantity))
                    .unit("EA")
                    .baseQuantity(new BigDecimal(baseQuantity))
                    .baseUnit("EA")
                    .siteId(1L)
                    .warehouseId(2L)
                    .entryType(reversal ? PrdInvRef.REVERSAL : PrdInvRef.NORMAL)
                    .entrySign((short) (reversal ? -1 : 1))
                    .originalRefId(reversal ? headerId + 9_999L : null)
                    .transactionDate(date)
                    .documentDate(date)
                    .approvedDate(date)
                    .createDate(date)
                    .modifiedDate(date)
                    .build());
        }
    }
}
