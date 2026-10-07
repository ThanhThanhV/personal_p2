package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Query va JDBC chay that tren schema H2 rieng; khong chay DDL vao dev/beta. */
@DataJpaTest
@ContextConfiguration(classes = GrPoStatusRepoJpaTest.TestApplication.class,
        initializers = GrPoStatusRepoJpaTest.SafeDatabase.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit_usage;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service_h2",
        "spring.jpa.hibernate.ddl-auto=create-only", "spring.flyway.enabled=false", "TZ=Asia/Ho_Chi_Minh"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class AuditAdjustmentUsageRepoJpaTest {
    @Autowired EntityManager em;
    @Autowired InvTransactionRepo repo;

    @Test
    void batchUsageGomNhieuAuditDungTenantTrangThaiVaLoaiTruChinhPhieu() {
        audit(10L, 137L); audit(20L, 137L); audit(30L, 138L);
        headerAndLine(101L, 137L, 1, 10L, "AUDIT");
        headerAndLine(102L, 137L, 2, 20L, "AUDIT");
        headerAndLine(103L, 137L, 5, 10L, "AUDIT");
        headerAndLine(104L, 137L, 3, 10L, "AUDIT");
        headerAndLine(105L, 137L, 4, 10L, "AUDIT");
        headerAndLine(106L, 138L, 1, 30L, "AUDIT");
        headerAndLine(107L, 137L, 1, 10L, "AUDIT");
        em.find(InvTransaction.class, 1107L).setStatus(0);
        headerAndLine(108L, 137L, 1, 10L, "AUDIT");
        em.find(InvHeader.class, 108L).setRefType("DOCUMENT-CANCEL");
        em.flush(); em.clear();
        var usage = repo.findAuditAdjustmentUsage(137L, List.of(10L, 20L, 30L), -1L);
        assertThat(usage).extracting(InvTransactionRepo.AuditAdjustmentUsage::getId)
                .containsExactly(1101L, 1103L, 1102L);
        assertThat(repo.findAuditAdjustmentUsage(137L, List.of(10L, 20L), 102L))
                .extracting(InvTransactionRepo.AuditAdjustmentUsage::getId).containsExactly(1101L, 1103L);
    }

    @Test
    void duLieuCuKhongCoRefTypeVanDuocDemVaDongChuaResolveKhongBiBoQua() {
        audit(10L, 137L);
        headerAndLine(101L, 137L, 1, 10L, null);
        headerAndLine(102L, 137L, 2, 10L, null);
        em.find(InvTransaction.class, 1102L).setRefId(null);
        em.flush(); em.clear();
        var usage = repo.findAuditAdjustmentUsage(137L, List.of(10L), -1L);
        assertThat(usage).hasSize(2);
        assertThat(usage).filteredOn(row -> row.getId().equals(1102L)).singleElement()
                .satisfies(row -> assertThat(row.getDetailId()).isNull());
    }

    @Test
    void dongMoiThamChieuHongVanTraUsageDeBusinessChanKhongTinhThieu() {
        audit(10L, 137L);
        headerAndLine(101L, 137L, 5, 10L, "AUDIT");
        em.find(InvTransaction.class, 1101L).setRefId(999L);
        em.find(InvHeader.class, 101L).setRefCode(null);
        em.flush(); em.clear();
        assertThat(repo.findAuditAdjustmentUsage(137L, List.of(10L), -1L)).singleElement()
                .satisfies(row -> assertThat(row.getDetailId()).isNull());
    }

    @Test
    void customJdbcBatchInsertUpdateGiuDuRefTypeVaThamChieu() {
        InvTransactionCustomRepo custom = new InvTransactionCustomRepo() {
            @Override public String getDBSchema() { return "scm_inv_service_h2"; }
        };
        var context = RequestContext.of(137L, "audit-test");
        var row = InvTransactionDTO.builder().id(900L).isNew(true).invHeaderId(901L)
                .itemId(1L).siteId(2L).warehouseId(3L).pricingMethod("LOT")
                .quantity(BigDecimal.ONE).unit("KG").refType("AUDIT")
                .refHeaderCode("AUDIT-10").refCode("AUDIT-10").refId(11L).build();
        em.unwrap(Session.class).doWork(connection -> custom.processSaveAll(connection, context, List.of(row)));
        em.clear();
        assertThat(em.find(InvTransaction.class, 900L).getRefType()).isEqualTo("AUDIT");
        row.setNew(false); row.setRefId(21L); row.setRefHeaderCode("AUDIT-20");
        row.setQuantity(new BigDecimal("2"));
        em.unwrap(Session.class).doWork(connection -> custom.processSaveAll(connection, context, List.of(row)));
        em.clear();
        var saved = em.find(InvTransaction.class, 900L);
        assertThat(saved.getRefType()).isEqualTo("AUDIT");
        assertThat(saved.getRefId()).isEqualTo(21L);
        assertThat(saved.getRefHeaderCode()).isEqualTo("AUDIT-20");
        assertThat(saved.getQuantity()).isEqualByComparingTo("2");
    }

    private void audit(long id, long company) {
        em.persist(InvAudit.builder().id(id).companyId(company).code("AUDIT-" + id)
                .siteId(2L).warehouseId(3L).status(1).build());
        em.persist(InvAuditDetail.builder().id(id + 1).companyId(company).auditId(id)
                .itemId(1L).lotId(4L).unit("KG").discrepancy(new BigDecimal("-10")).build());
    }

    private void headerAndLine(long id, long company, int status, long auditId, String refType) {
        Instant date = Instant.parse("2026-10-02T00:00:00Z");
        em.persist(InvHeader.builder().id(id).companyId(company).code("ADJ-" + id)
                .transaction("ADJ-OUT").transType("ADJ-OUT").transCode("IN008").type("AUDIT")
                .refCode("AUDIT-" + auditId).transDate(date).documentDate(date)
                .currency("VND").exchangeRate(BigDecimal.ONE).status(status).build());
        em.persist(InvTransaction.builder().id(id + 1000).companyId(company).invHeaderId(id)
                .itemId(1L).siteId(2L).warehouseId(3L).lotId(4L).quantity(BigDecimal.ONE).unit("KG")
                .refType(refType).refId(auditId + 1).refHeaderCode("AUDIT-" + auditId).status(1).build());
    }
}
