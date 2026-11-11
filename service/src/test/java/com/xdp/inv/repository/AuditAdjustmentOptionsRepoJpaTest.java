package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.*;
import com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest;
import com.xdp.inv.repository.custom.AuditAdjustmentOptionsCustomRepo;
import com.xdp.lib.dto.RequestContext;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.hibernate.Session;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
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
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Query that: tenant, phan trang, tham chieu va ma tran han muc theo trang thai dau phieu. */
@DataJpaTest
@ContextConfiguration(classes = AuditAdjustmentOptionsRepoJpaTest.TestApplication.class,
        initializers = GrPoStatusRepoJpaTest.SafeDatabase.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit_options;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service_h2",
        "spring.jpa.hibernate.ddl-auto=create-only", "spring.flyway.enabled=false", "TZ=Asia/Ho_Chi_Minh"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
public class AuditAdjustmentOptionsRepoJpaTest {
    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                    classes = {InvAuditDetailRepo.class, InvTransactionRepo.class, LotMasterRepo.class, InvAuditRepo.class}),
            excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!InvAuditDetailRepo|InvTransactionRepo|LotMasterRepo|InvAuditRepo).*"))
    static class TestApplication { }

    @Autowired EntityManager em;
    @Autowired InvTransactionRepo transactions;
    @Autowired LotMasterRepo lots;
    @Autowired InvAuditRepo audits;
    @Autowired InvAuditDetailRepo auditDetails;

    @Test
    void pickerDieuChinhTraDuDanhMucVaLocNhieuIdMa() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-20"); source(30L, 138L, 1, "-10");
        em.persist(Site.builder().id(2L).companyId(137L).code("S1").name("Nha may 1").build());
        em.persist(Site.builder().id(4L).companyId(137L).code("S2").name("Nha may 2").build());
        em.persist(Warehouse.builder().id(3L).companyId(137L).siteId(2L).code("W1").name("Kho 1").build());
        em.persist(Warehouse.builder().id(5L).companyId(137L).siteId(4L).code("W2").name("Kho 2").build());
        em.persist(WarehouseLocation.builder().id(100L).companyId(137L).warehouseId(3L).code("L1").name("Vi tri 1").build());
        em.persist(WarehouseLocation.builder().id(200L).companyId(137L).warehouseId(5L).code("L2").name("Vi tri 2").build());
        em.find(LotMaster.class, 14L).setLocationId(100L);
        em.find(LotMaster.class, 24L).setSiteId(4L); em.find(LotMaster.class, 24L).setWarehouseId(5L);
        em.find(LotMaster.class, 24L).setLocationId(200L);
        em.find(InvAudit.class, 20L).setSiteId(4L); em.find(InvAudit.class, 20L).setWarehouseId(5L);
        em.find(Item.class, 12L).setName("Hang 1"); em.find(Item.class, 22L).setName("Hang 2");
        var request = options("ADJ-OUT", Set.of("AUDIT-10", "AUDIT-20", "AUDIT-30"));
        request.setSiteIds(Set.of(2L, 4L)); request.setSiteCodes(Set.of("WRONG"));
        request.setWarehouseIds(Set.of(3L, 5L)); request.setWarehouseCodes(Set.of("WRONG"));
        request.setLocationIds(Set.of(100L, 200L)); request.setLocationCodes(Set.of("WRONG"));
        request.setItemIds(Set.of(12L, 22L)); request.setItemCodes(Set.of("WRONG"));
        request.setLotIds(Set.of(14L, 24L)); request.setLotCodes(Set.of("WRONG"));
        assertThat(detailRows(request)).hasSize(2).first().satisfies(row -> {
            assertThat(row.itemCode()).isEqualTo("ITEM-10"); assertThat(row.itemName()).isEqualTo("Hang 1");
            assertThat(row.siteCode()).isEqualTo("S1"); assertThat(row.siteName()).isEqualTo("Nha may 1");
            assertThat(row.warehouseCode()).isEqualTo("W1"); assertThat(row.warehouseName()).isEqualTo("Kho 1");
            assertThat(row.locationCode()).isEqualTo("L1"); assertThat(row.locationName()).isEqualTo("Vi tri 1");
        });
        request.setSiteIds(Set.of()); request.setSiteCodes(Set.of("s1", "s2"));
        request.setWarehouseIds(Set.of()); request.setWarehouseCodes(Set.of("w1", "w2"));
        request.setLocationIds(Set.of()); request.setLocationCodes(Set.of("l1", "l2"));
        request.setItemIds(Set.of()); request.setItemCodes(Set.of("item-10", "item-20"));
        request.setLotIds(Set.of()); request.setLotCodes(Set.of("lot-10", "lot-20"));
        assertThat(detailRows(request)).hasSize(2);
        var headers = query(repo -> repo.findHeaders(RequestContext.of(137L, "test"), request, PageRequest.of(0, 1), Map.of()));
        assertThat(headers.getTotalElements()).isEqualTo(2);
        request.setLocationCodes(Set.of("L2"));
        assertThat(detailRows(request)).singleElement().satisfies(row -> assertThat(row.refId()).isEqualTo(21L));
        request.setLocationCodes(Set.of("#")); request.setSiteId(2L);
        assertThat(detailRows(request)).singleElement().satisfies(row -> assertThat(row.refId()).isEqualTo(11L));
        request.setSiteId(null); request.setLocationCodes(Set.of("#"));
        adjustment(101L, 1, 10, "AUDIT");
        assertThat(detailRows(request)).singleElement().satisfies(row -> assertThat(row.refId()).isEqualTo(21L));
    }

    /** Legacy H2 catalog projection; runtime đã đổi, kiểm bằng LotServiceMdReadTest không DB.
    @Test
    void lotSearchTraDuDanhMucVaKhongLoaiLoCapKho() {
        em.persist(Site.builder().id(2L).companyId(137L).code("SITE").name("Nha may").build());
        em.persist(Warehouse.builder().id(3L).companyId(137L).siteId(2L).code("WH").name("Kho").build());
        em.persist(WarehouseLocation.builder().id(100L).companyId(137L).warehouseId(3L)
                .code("LOC").name("Vi tri").pathName("Kho||Vi tri").build());
        em.persist(Involve.builder().id(400L).companyId(137L).entity("Site").entityId(2L)
                .involveId("test").role("admin").build());
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        em.find(Item.class, 12L).setName("Hang hoa");
        em.find(LotMaster.class, 24L).setLocationId(100L);
        // Tenant khac tham chieu ID danh muc cua tenant hien tai van khong duoc tra vao ket qua.
        source(30L, 138L, 1, "-10");
        em.flush(); em.clear();
        var page = lotSearch("test", "#", PageRequest.of(0, 1));
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(24L);
            assertThat(row.getItemId()).isEqualTo(22L); assertThat(row.getItemCode()).isEqualTo("ITEM-20");
            assertThat(row.getSiteId()).isEqualTo(2L); assertThat(row.getSiteCode()).isEqualTo("SITE");
            assertThat(row.getSiteName()).isEqualTo("Nha may");
            assertThat(row.getWarehouseId()).isEqualTo(3L); assertThat(row.getWarehouseCode()).isEqualTo("WH");
            assertThat(row.getWarehouseName()).isEqualTo("Kho");
            assertThat(row.getLocationId()).isEqualTo(100L); assertThat(row.getLocationCode()).isEqualTo("LOC");
            assertThat(row.getLocationName()).isEqualTo("Kho > Vi tri");
        });
        var warehouseLot = lotSearch("test", "#", PageRequest.of(1, 1)).getContent().getFirst();
        assertThat(warehouseLot.getId()).isEqualTo(14L);
        assertThat(warehouseLot.getItemName()).isEqualTo("Hang hoa");
        assertThat(warehouseLot.getLocationId()).isNull(); assertThat(warehouseLot.getLocationCode()).isNull();
        assertThat(warehouseLot.getLocationName()).isNull();
        // Mapper runtime bo null; rieng bo ID/ma/ten danh muc van phai hien key de UI dung chung.
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .setDefaultPropertyInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL);
        var json = mapper.valueToTree(warehouseLot);
        assertThat(json.has("locationId")).isTrue(); assertThat(json.get("locationId").isNull()).isTrue();
        assertThat(json.has("locationCode")).isTrue(); assertThat(json.get("locationCode").isNull()).isTrue();
        assertThat(json.has("locationName")).isTrue(); assertThat(json.get("locationName").isNull()).isTrue();
        assertThat(json.get("siteId").longValue()).isEqualTo(2L);
        assertThat(json.get("warehouseName").textValue()).isEqualTo("Kho");
        assertThat(lotSearch("test", "LOC", PageRequest.of(0, 20)).getTotalElements()).isEqualTo(1);
        assertThat(lotSearch("no-permission", "#", PageRequest.of(0, 20))).isEmpty();
    }
     */

    /** Legacy H2 catalog projection; runtime đã đổi, kiểm bằng LotServiceMdReadTest không DB.
    private org.springframework.data.domain.Page<com.xdp.inv.dto.response.LotMasterResponse> lotSearch(
            String requester, String locationCode, org.springframework.data.domain.Pageable pageable) {
        return lots.search(137L, requester, "#", Set.of("#"), Set.of("#"), locationCode, "#", "#", Set.of("#"),
                null, null, BigDecimal.valueOf(-1), BigDecimal.valueOf(-1), -1,
                Set.of(-1L), Set.of(-1L), pageable);
    }
     */

    /** Legacy H2 catalog query; dùng InvAuditMdReadTest để kiểm runtime MD không DB.
    @Test
    void boLocIdLonPhaiBindLongKhongSuyDienInteger() {
        long auditId = 690925989928448L;
        source(auditId, 137L, 1, "-10");
        em.flush(); em.clear();
        var filter = new com.xdp.inv.dto.search.InvAuditDetailSearch();
        filter.setItemId(auditId + 2); filter.setItemCode("WRONG");
        filter.setLotId(auditId + 4); filter.setLotCode("WRONG");
        assertThat(auditDetails.getBySearch(137L, auditId, filter, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(1);
        filter.setSiteId(666511402641152L);
        assertThat(auditDetails.getBySearch(137L, auditId, filter, PageRequest.of(0, 20))).isEmpty();
        filter.setSiteId(null); filter.setWarehouseId(666513873057536L);
        assertThat(auditDetails.getBySearch(137L, auditId, filter, PageRequest.of(0, 20))).isEmpty();
        filter.setWarehouseId(null); filter.setLocationId(666513873057537L);
        try (var rows = auditDetails.getByList(137L, auditId, filter)) { assertThat(rows.toList()).isEmpty(); }
    }
     */

    /** Legacy H2 catalog query; dùng InvAuditMdReadTest để kiểm runtime MD không DB.
    @Test
    void timDongKiemKeTheoCapKhoViTriIdMaVaPhanTrang() {
        source(10L, 137L, 1, "-10");
        em.persist(Site.builder().id(2L).companyId(137L).code("SITE").name("Nha may").build());
        em.persist(Warehouse.builder().id(3L).companyId(137L).siteId(2L).code("WH").name("Kho").build());
        em.persist(WarehouseLocation.builder().id(100L).companyId(137L).warehouseId(3L)
                .code("LOC").name("Vi tri").build());
        em.persist(LotMaster.builder().id(15L).companyId(137L).code("LOT-LOC").itemId(12L)
                .siteId(2L).warehouseId(3L).locationId(100L).build());
        em.persist(InvAuditDetail.builder().id(16L).companyId(137L).auditId(10L)
                .itemId(12L).lotId(15L).unit("KG").status(5).build());
        // Lo co locationId nhung thieu vi tri trong danh muc khong duoc coi la cap vi tri hop le.
        em.persist(LotMaster.builder().id(17L).companyId(137L).code("LOT-ORPHAN").itemId(12L)
                .siteId(2L).warehouseId(3L).locationId(999L).build());
        em.persist(InvAuditDetail.builder().id(18L).companyId(137L).auditId(10L)
                .itemId(12L).lotId(17L).unit("KG").status(5).build());
        source(20L, 138L, 1, "-10");
        em.flush(); em.clear();

        var filter = new com.xdp.inv.dto.search.InvAuditDetailSearch();
        var page = auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 1));
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).extracting(com.xdp.inv.dto.response.ItemAuditDetail::getId).containsExactly(11L);
        assertThat(auditDetails.getBySearch(138L, 10L, filter, PageRequest.of(0, 20))).isEmpty();
        filter.setStorageScope(" warehouse ");
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20)).getContent())
                .extracting(com.xdp.inv.dto.response.ItemAuditDetail::getId).containsExactly(11L);
        filter.setStorageScope("location");
        var row = auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20)).getContent().getFirst();
        assertThat(row.getId()).isEqualTo(16L);
        assertThat(row.getSiteId()).isEqualTo(2L); assertThat(row.getSiteCode()).isEqualTo("SITE");
        assertThat(row.getWarehouseId()).isEqualTo(3L); assertThat(row.getWarehouseCode()).isEqualTo("WH");
        assertThat(row.getLocationId()).isEqualTo(100L); assertThat(row.getLocationCode()).isEqualTo("LOC");
        assertThat(row.getItemId()).isEqualTo(12L); assertThat(row.getLotId()).isEqualTo(15L);

        filter.setSiteId(2L); filter.setSiteCode("WRONG");
        filter.setWarehouseId(3L); filter.setWarehouseCode("WRONG");
        filter.setLocationId(100L); filter.setLocationCode("WRONG");
        filter.setItemId(12L); filter.setItemCode("WRONG");
        filter.setLotId(15L); filter.setLotCode("WRONG");
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(1);
        assertThat(auditDetails.search(137L, "AUDIT-10", filter, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(1);
        try (var rows = auditDetails.getByList(137L, 10L, filter)) { assertThat(rows.toList()).hasSize(1); }

        filter.setSiteId(null); filter.setSiteCode("site");
        filter.setWarehouseId(null); filter.setWarehouseCode("wh");
        filter.setLocationId(null); filter.setLocationCode("loc");
        filter.setItemId(null); filter.setItemCode("item-");
        filter.setLotId(null); filter.setLotCode("lot-l");
        filter.setKeyword("item-10"); filter.setState("#"); filter.setStatus(5);
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(1);
        filter.setKeyword("missing");
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20))).isEmpty();
        filter.setKeyword(null); filter.setStatus(1);
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20))).isEmpty();
        filter.setStatus(null); filter.setState("MISSING");
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20))).isEmpty();
        filter.setState(null); filter.setStorageScope("WAREHOUSE");
        assertThat(auditDetails.getBySearch(137L, 10L, filter, PageRequest.of(0, 20))).isEmpty();
    }
     */

    @Test
    void boLocKiemKeMacDinhVaChanStorageScopeIdSai() {
        var filter = new com.xdp.inv.dto.search.InvAuditDetailSearch();
        filter.validateFilters();
        assertThat(filter.getStorageScope()).isEqualTo("#");
        filter.setStorageScope("invalid");
        org.assertj.core.api.Assertions.assertThatThrownBy(filter::validateFilters)
                .isInstanceOf(com.xdp.lib.exceptions.BusinessException.class);
        filter.setStorageScope("#"); filter.setLotId(0L);
        org.assertj.core.api.Assertions.assertThatThrownBy(filter::validateFilters)
                .isInstanceOf(com.xdp.lib.exceptions.BusinessException.class);
    }

    @Test
    void duongCuJdbcVaJpaCungGhiVersionGayLoiFlush() {
        source(10L, 137L, 2, "-10");
        em.flush(); em.clear();
        InvAuditDetail row = em.find(InvAuditDetail.class, 11L);
        row.setStatus(1);
        var custom = new com.xdp.inv.repository.custom.InvAuditDetailCustomRepo() {
            @Override public String getDBSchema() { return "scm_inv_service_h2"; }
        };
        em.unwrap(Session.class).doWork(connection -> custom.processSaveAll(
                connection, RequestContext.of(137L, "workflow"), List.of(row)));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> em.flush())
                .isInstanceOf(jakarta.persistence.OptimisticLockException.class);
    }

    @Test
    void callbackCapNhatTrangThaiTheoAuditKhongInsertLaiVaGiuSnapshot() {
        source(10L, 137L, 2, "-10"); source(20L, 137L, 2, "-20");
        em.flush(); em.clear();
        assertThat(auditDetails.updateWorkflowStatus(137L, 10L, 1, Instant.now(), "workflow")).isEqualTo(1);
        assertThat(auditDetails.updateWorkflowStatus(138L, 20L, 1, Instant.now(), "workflow")).isZero();
        em.clear();
        assertThat(em.find(InvAuditDetail.class, 11L).getStatus()).isEqualTo(1);
        assertThat(em.find(InvAuditDetail.class, 11L).getDiscrepancy()).isEqualByComparingTo("-10");
        assertThat(em.find(InvAuditDetail.class, 21L).getStatus()).isNotEqualTo(1);
    }

    @Test
    void entityTaoDuCotVaIndexCuaMigrationKiemKe() {
        em.unwrap(Session.class).doWork(connection -> {
            DatabaseMetaData metadata = connection.getMetaData();
            try (var columns = metadata.getColumns(null, "scm_inv_service_h2", "inv_transaction", "ref_type")) {
                assertThat(columns.next()).isTrue();
                assertThat(columns.getInt("DATA_TYPE")).isEqualTo(Types.VARCHAR);
                assertThat(columns.getInt("COLUMN_SIZE")).isEqualTo(50);
            }
            try (var columns = metadata.getColumns(null, "scm_inv_service_h2", "inv_audit", "location_id")) {
                assertThat(columns.next()).isTrue();
                assertThat(columns.getInt("DATA_TYPE")).isEqualTo(Types.BIGINT);
            }
            assertIndex(metadata, "inv_transaction", "inv_transaction_idx_ref",
                    "company_id", "ref_type", "ref_id");
            assertIndex(metadata, "inv_audit", "inv_audit_idx_adjustment_picker",
                    "company_id", "status", "id");
            assertIndex(metadata, "inv_audit_detail", "inv_audit_detail_idx_adjustment_picker",
                    "company_id", "id");
            assertIndex(metadata, "inv_audit", "inv_audit_idx_storage",
                    "company_id", "site_id", "warehouse_id", "location_id");
        });
    }

    private void assertIndex(DatabaseMetaData metadata, String table, String index, String... expectedColumns)
            throws SQLException {
        Map<Short, String> columns = new TreeMap<>();
        try (var indexes = metadata.getIndexInfo(null, "scm_inv_service_h2", table, false, false)) {
            while (indexes.next()) {
                if (index.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
                    columns.put(indexes.getShort("ORDINAL_POSITION"), indexes.getString("COLUMN_NAME"));
                }
            }
        }
        assertThat(columns.values()).containsExactly(expectedColumns);
    }

    @Test
    void layAuditIdsDangScalarDeKhoaTruocKhiDocEntity() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        em.flush(); em.clear();
        assertThat(auditDetails.findAuditIdsByDetailIds(137L, Set.of(11L, 21L)))
                .containsExactlyInAnyOrder(10L, 20L);
        assertThat(auditDetails.findAuditIdsByDetailIds(138L, Set.of(11L, 21L))).isEmpty();
    }

    @Test
    void ungVienDungTenantChieuTrangThaiVaPhanTrangNhieuPhieu() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        source(30L, 137L, 1, "10"); source(40L, 137L, 2, "-10");
        source(50L, 138L, 1, "-10"); source(60L, 137L, 1, "0");
        source(70L, 137L, 1, "-10"); em.find(InvAuditDetail.class, 71L).setStatus(0);
        em.flush(); em.clear();
        assertThat(detailCandidates("ADJ-OUT", Set.of("AUDIT-10", "AUDIT-20", "AUDIT-30", "AUDIT-40", "AUDIT-50", "AUDIT-60", "AUDIT-70")))
                .extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId).containsExactly(11L, 21L);
        assertThat(detailCandidates("ADJ-IN", Set.of("AUDIT-30")))
                .extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId).containsExactly(31L);
        assertThat(detailCandidates("ADJ-OUT", Set.of("AUDIT-20")))
                .extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId).containsExactly(21L);
        var page = query(repo -> repo.findHeaders(RequestContext.of(137L, "test"), options("ADJ-OUT", Set.of()),
                PageRequest.of(0, 1), Map.of()));
        assertThat(page.getContent()).extracting(com.xdp.inv.dto.response.AuditAdjustmentHeaderOption::auditId).containsExactly(10L);
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getTotalPages()).isEqualTo(2);
    }

    @Test
    void boLocHangLoKhoVaThamChieuTenantKhongChoChonSaiNguon() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        // Du lieu sai lien ket tenant: detail company 137 tro vao lot company 138.
        em.find(LotMaster.class, 24L).setCompanyId(138L);
        em.flush(); em.clear();
        var request = options("ADJ-OUT", Set.of("AUDIT-10", "AUDIT-20"));
        request.setAuditCode("AUDIT-"); request.setItemCode("ITEM-10"); request.setLotCode("LOT-10");
        request.setSiteId(2L); request.setWarehouseId(3L);
        assertThat(detailRows(request))
                .extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId).containsExactly(11L);
        request.setItemCode(null); request.setLotCode(null);
        assertThat(detailRows(request))
                .extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId).containsExactly(11L);
        request.setSiteId(99L);
        assertThat(detailRows(request)).isEmpty();
    }

    @Test
    void keoNhieuLanNhapChoDuyetDaDuyetKhongCongLapHuyTuChoiTraHanMuc() {
        source(10L, 137L, 1, "-10");
        adjustment(101L, 5, 3, "AUDIT"); adjustment(102L, 5, 2, "AUDIT");
        for (int status : new int[]{5, 2, 1, 6}) {
            em.find(InvHeader.class, 101L).setStatus(status);
            em.flush(); em.clear();
            assertThat(remaining(-1L)).isEqualByComparingTo("5");
            // Validate chinh phieu 101: bo phan cu cua no va tinh lai luong moi.
            assertThat(remaining(101L)).isEqualByComparingTo("8");
        }
        for (int status : new int[]{3, 4, 0, 7, 8}) {
            em.find(InvHeader.class, 101L).setStatus(status);
            em.flush(); em.clear();
            assertThat(remaining(-1L)).isEqualByComparingTo("8");
        }
        em.find(InvHeader.class, 102L).setStatus(4);
        em.flush(); em.clear();
        assertThat(remaining(-1L)).isEqualByComparingTo("10");
    }

    @Test
    void duLieuLegacyCoRefIdKhongDuocNhanDoiTheoRefCodeHeader() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        adjustment(101L, 5, 3, null);
        em.find(InvHeader.class, 101L).setRefCode("AUDIT-20");
        em.flush(); em.clear();
        assertThat(transactions.findAuditAdjustmentUsage(137L, List.of(10L, 20L), -1L))
                .singleElement().satisfies(usage -> assertThat(usage.getAuditId()).isEqualTo(10L));
    }

    @Test
    void loaiPhieuHetHanMucTruocPhanTrangVaDemTong() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10"); source(30L, 137L, 1, "-10");
        adjustment(101L, 1, 10, "AUDIT");
        adjustment(102L, 2, 4, "AUDIT"); linkAdjustment(102L, 20L);
        adjustment(103L, 5, 3, "AUDIT"); linkAdjustment(103L, 30L);
        var request = options("ADJ-OUT", Set.of("AUDIT-10", "AUDIT-20", "AUDIT-30"));
        for (int pageIndex = 0; pageIndex < 2; pageIndex++) {
            int selectedPage = pageIndex;
            var page = query(repo -> repo.findHeaders(RequestContext.of(137L, "test"), request,
                    PageRequest.of(selectedPage, 1), Map.of()));
            assertThat(page.getContent()).extracting(com.xdp.inv.dto.response.AuditAdjustmentHeaderOption::auditId)
                    .containsExactly(pageIndex == 0 ? 20L : 30L);
            assertThat(page.getTotalElements()).isEqualTo(2);
            assertThat(page.getTotalPages()).isEqualTo(2);
        }
        var rows = detailRows(request);
        assertThat(rows).extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId)
                .containsExactly(21L, 31L);
        assertThat(rows.getFirst().remainingQuantity()).isEqualByComparingTo("6");
        assertThat(rows.getFirst().usedDocumentCodes()).containsExactly("ADJ-102");
        var beyond = query(repo -> repo.findHeaders(RequestContext.of(137L, "test"), request,
                PageRequest.of(5, 1), Map.of()));
        assertThat(beyond.getContent()).isEmpty();
        assertThat(beyond.getTotalElements()).isEqualTo(2);
    }

    @Test
    void chiTietMotPhieuTraHetHonMotTramDongKhongCatTrang() {
        source(10L, 137L, 1, "-10");
        for (long index = 0; index < 101; index++) {
            long id = 1000 + index * 10;
            em.persist(Item.builder().id(id + 2).companyId(137L).code("ITEM-" + id).unit("KG").build());
            em.persist(LotMaster.builder().id(id + 4).companyId(137L).code("LOT-" + id)
                    .itemId(id + 2).siteId(2L).warehouseId(3L).build());
            em.persist(InvAuditDetail.builder().id(id + 1).companyId(137L).auditId(10L).itemId(id + 2)
                    .lotId(id + 4).unit("KG").unitCost(BigDecimal.ONE)
                    .discrepancy(new BigDecimal("-10")).status(5).build());
        }
        // Phieu co hon 100 dong van phai tra toan bo dong con han muc trong mot response.
        assertThat(detailCandidates("ADJ-OUT", Set.of("AUDIT-10")))
                .hasSize(102)
                .extracting(com.xdp.inv.dto.response.AuditAdjustmentTransactionOption::refId)
                .startsWith(11L, 1001L)
                .endsWith(2001L);
    }

    @Test
    void trangThaiDauPhieuQuyetDinhHienThiLaiNguonDaKeoHet() {
        source(10L, 137L, 1, "-10"); adjustment(101L, 5, 10, "AUDIT");
        var request = options("ADJ-OUT", Set.of("AUDIT-10"));
        for (int status : new int[]{5, 2, 1, 6, 3, 4}) {
            em.find(InvHeader.class, 101L).setStatus(status);
            boolean consumes = status == 5 || status == 2 || status == 1 || status == 6;
            assertThat(query(repo -> repo.findHeaders(RequestContext.of(137L, "test"), request,
                    PageRequest.of(0, 10), Map.of())).getTotalElements()).isEqualTo(consumes ? 0 : 1);
            assertThat(detailRows(request)).hasSize(consumes ? 0 : 1);
        }
    }

    @Test
    void queryDungSoLuongDaQuyDoiVaPhatHienThamChieuHongTheoBatch() {
        source(10L, 137L, 1, "-10"); adjustment(101L, 5, 1, "AUDIT");
        var transaction = em.find(InvTransaction.class, 1101L);
        transaction.setUnit("TON"); transaction.setQuantity(new BigDecimal("0.004"));
        var request = options("ADJ-OUT", Set.of("AUDIT-10"));
        var convertedUsage = query(repo -> repo.findNonCanonicalUsage(RequestContext.of(137L, "test"), request));
        assertThat(convertedUsage)
                .singleElement().satisfies(usage -> assertThat(usage.id()).isEqualTo(1101L));
        var rows = query(repo -> repo.findDetails(RequestContext.of(137L, "test"), request,
                Map.of(1101L, new BigDecimal("4"))));
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.draftQuantity()).isEqualByComparingTo("4");
            assertThat(row.remainingQuantity()).isEqualByComparingTo("6");
        });
        transaction.setUnit("KG"); transaction.setQuantity(BigDecimal.ONE);
        var canonicalUsage = query(repo -> repo.findNonCanonicalUsage(RequestContext.of(137L, "test"), request));
        assertThat(canonicalUsage).isEmpty();
        transaction.setRefId(999L);
        var brokenUsage = query(repo -> repo.findNonCanonicalUsage(RequestContext.of(137L, "test"), request));
        assertThat(brokenUsage)
                .singleElement().satisfies(usage -> assertThat(usage.detailId()).isEqualTo(999L));
    }

    @Test
    void queryNguonVaPickerGioiHanDungViTriHeaderVaKhongLamHongPhieuCu() {
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        em.find(InvAudit.class, 10L).setLocationId(100L);
        em.find(LotMaster.class, 14L).setLocationId(100L);
        em.find(LotMaster.class, 14L).setStatus(1);
        em.persist(WarehouseLocation.builder().id(100L).companyId(137L).warehouseId(3L)
                .code("LOC-100").name("Vi tri 100").build());
        em.find(InvAudit.class, 20L).setLocationId(200L);
        em.find(LotMaster.class, 24L).setLocationId(999L);
        em.find(LotMaster.class, 24L).setStatus(1);
        em.persist(WarehouseLocation.builder().id(999L).companyId(137L).warehouseId(3L)
                .code("LOC-999").name("Vi tri 999").build());
        var request = options("ADJ-OUT", Set.of("AUDIT-10", "AUDIT-20"));
        var headers = query(repo -> repo.findHeaders(RequestContext.of(137L, "test"), request, PageRequest.of(0, 10), Map.of()));
        assertThat(headers.getContent()).singleElement().satisfies(row -> {
            assertThat(row.locationId()).isEqualTo(100L);
            assertThat(row.locationCode()).isEqualTo("LOC-100");
            assertThat(row.locationName()).isEqualTo("Vi tri 100");
        });
        var details = detailRows(request);
        assertThat(details).singleElement().satisfies(row -> {
            assertThat(row.refId()).isEqualTo(11L);
            assertThat(row.refCode()).isNull();
            assertThat(row.refHeaderCode()).isEqualTo("AUDIT-10");
            assertThat(row.locationId()).isEqualTo(100L);
            assertThat(row.locationCode()).isEqualTo("LOC-100");
            assertThat(row.locationName()).isEqualTo("Vi tri 100");
        });
        request.setLocationId(999L);
        assertThat(detailRows(request)).isEmpty();
        // Phieu cu null location giu pham vi kho; khong tu gan mot vi tri bat ky.
        em.find(InvAudit.class, 20L).setLocationId(null);
        assertThat(detailRows(request)).singleElement().satisfies(row -> {
            assertThat(row.refId()).isEqualTo(21L);
            assertThat(row.locationId()).isEqualTo(999L);
            assertThat(row.locationCode()).isEqualTo("LOC-999");
        });
        em.flush();
        // Lot da co trong chinh audit bi loai; lot trong audit khac van chon duoc.
        assertThat(lots.findLotByAuditByIds(137L, 2L, 3L, 100L, 90L)).extracting(LotMaster::getId).containsExactly(14L);
        assertThat(lots.findLotByAuditByIds(137L, 2L, 3L, 100L, 10L)).isEmpty();
        assertThat(lots.findLotByAuditByIds(138L, 2L, 3L, 100L, 90L)).isEmpty();
        assertThat(lots.findLotByAuditByIds(137L, 2L, 3L, null, 90L)).extracting(LotMaster::getId).containsExactly(14L, 24L);
    }

    @Test
    void nativeSearchWebMobileLocViTriVaTraProjectionDung() {
        // H2 khong co ham PostgreSQL nay; adapter giu nguyen ngu nghia membership cua workflow group.
        em.createNativeQuery("CREATE ALIAS IF NOT EXISTS ARRAY_POSITION FOR 'com.xdp.inv.repository.AuditAdjustmentOptionsRepoJpaTest.arrayPosition'").executeUpdate();
        // Cac bang workflow ngoai service duoc stub rong, khong dung DB runtime.
        em.createNativeQuery("CREATE TABLE IF NOT EXISTS scm_inv_service_h2.workflow_task(id BIGINT, root_id BIGINT, status INT)").executeUpdate();
        em.createNativeQuery("CREATE TABLE IF NOT EXISTS scm_inv_service_h2.workflow_task_involve(task_id BIGINT, involve_type VARCHAR, role VARCHAR, involve_id VARCHAR)").executeUpdate();
        em.createNativeQuery("CREATE TABLE IF NOT EXISTS scm_inv_service_h2.workflow_group(code VARCHAR, company_id BIGINT, involve_ids VARCHAR ARRAY)").executeUpdate();
        em.persist(Site.builder().id(2L).companyId(137L).code("SITE").build());
        em.persist(Warehouse.builder().id(3L).companyId(137L).siteId(2L).code("WH").build());
        em.persist(WarehouseLocation.builder().id(100L).companyId(137L).warehouseId(3L).code("LOC").build());
        source(10L, 137L, 1, "-10"); source(20L, 137L, 1, "-10");
        em.find(InvAudit.class, 10L).setLocationId(100L);
        em.find(InvAudit.class, 10L).setCreateBy("test");
        em.find(InvAudit.class, 20L).setCreateBy("test");
        em.flush();
        var page = audits.search(137L, "test", Set.of(2L), "#", -1L, -1L, 100L, "#", null, null, Set.of("#"), -1, PageRequest.of(0, 1));
        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(10L); assertThat(row.getLocationCode()).isNull();
        });
        assertThat(audits.searchWithTask(137L, "test", "#", -1L, -1L, 100L, "#", null, null,
                Set.of("#"), -1, 0, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(1);
        var mobile = audits.searchMobile(137L, "test", Set.of(2L), -1L, -1L, 100L, null, null, -1, "#", Set.of(-2L), Set.of(-2L), PageRequest.of(0, 1));
        assertThat(mobile.getContent()).singleElement().satisfies(row -> assertThat(row.getLocationId()).isEqualTo(100L));
        assertThat(audits.searchWithTaskMobile(137L, "test", -1L, -1L, 100L, null, null, -1, 0, "#", Set.of(-2L), Set.of(-2L), PageRequest.of(0, 1)).getTotalElements()).isEqualTo(1);
        assertThat(audits.searchMobile(138L, "test", Set.of(-2L), -1L, -1L, 100L, null, null, -1, "#", Set.of(-2L), Set.of(-2L), PageRequest.of(0, 1)).getContent()).isEmpty();
    }

    public static Integer arrayPosition(String[] values, String target) {
        if (values == null) return null;
        for (int i = 0; i < values.length; i++) if (java.util.Objects.equals(values[i], target)) return i + 1;
        return null;
    }

    @Test
    void batchCustomAuditLuuLocationDungViTriBindInsertUpdate() {
        var row = InvAudit.builder().id(90L).code("AUDIT-BATCH").companyId(137L)
                .siteId(2L).warehouseId(3L).locationId(100L).status(5).build();
        var repo = new com.xdp.inv.repository.custom.InvAuditCustomRepo() {
            @Override public String getDBSchema() { return "scm_inv_service_h2"; }
        };
        em.unwrap(Session.class).doWork(connection -> repo.processSaveAll(connection, RequestContext.of(137L, "test"), List.of(row)));
        em.clear();
        assertThat(em.find(InvAudit.class, 90L).getLocationId()).isEqualTo(100L);
        row.markNotNew(); row.setLocationId(200L);
        em.unwrap(Session.class).doWork(connection -> repo.processSaveAll(connection, RequestContext.of(137L, "test"), List.of(row)));
        em.clear();
        assertThat(em.find(InvAudit.class, 90L).getLocationId()).isEqualTo(200L);
    }

    private void linkAdjustment(long id, long auditId) {
        var row = em.find(InvTransaction.class, id + 1000);
        row.setItemId(auditId + 2); row.setLotId(auditId + 4); row.setRefId(auditId + 1);
        row.setRefHeaderCode("AUDIT-" + auditId);
        em.find(InvHeader.class, id).setRefCode("AUDIT-" + auditId);
    }

    private BigDecimal remaining(long exclude) {
        return new BigDecimal("10").subtract(transactions.findAuditAdjustmentUsage(137L, List.of(10L), exclude)
                .stream().map(InvTransactionRepo.AuditAdjustmentUsage::getQuantity).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private java.util.List<com.xdp.inv.dto.response.AuditAdjustmentTransactionOption> detailCandidates(
            String direction, Set<String> codes) {
        return detailRows(options(direction, codes));
    }

    private java.util.List<com.xdp.inv.dto.response.AuditAdjustmentTransactionOption> detailRows(
            AuditAdjustmentOptionsRequest request) {
        return query(repo -> repo.findDetails(RequestContext.of(137L, "test"), request, Map.of()));
    }

    private AuditAdjustmentOptionsRequest options(String direction, Set<String> codes) {
        var request = new AuditAdjustmentOptionsRequest(); request.setDirection(direction); request.setAuditCodes(codes); return request;
    }

    private <T> T query(Function<AuditAdjustmentOptionsCustomRepo, T> action) {
        em.flush();
        return em.unwrap(Session.class).doReturningWork(connection -> {
            var repo = new AuditAdjustmentOptionsCustomRepo(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
            ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service_h2");
            return action.apply(repo);
        });
    }

    private void source(long id, long company, int status, String discrepancy) {
        em.persist(Item.builder().id(id + 2).companyId(company).code("ITEM-" + id).unit("KG").build());
        em.persist(LotMaster.builder().id(id + 4).companyId(company).code("LOT-" + id)
                .itemId(id + 2).siteId(2L).warehouseId(3L).build());
        em.persist(InvAudit.builder().id(id).companyId(company).code("AUDIT-" + id)
                .siteId(2L).warehouseId(3L).status(status).build());
        em.persist(InvAuditDetail.builder().id(id + 1).companyId(company).auditId(id).itemId(id + 2)
                .lotId(id + 4).unit("KG").unitCost(BigDecimal.ONE).discrepancy(new BigDecimal(discrepancy)).status(5).build());
    }

    private void adjustment(long id, int status, int quantity, String refType) {
        var date = Instant.parse("2026-10-02T00:00:00Z");
        em.persist(InvHeader.builder().id(id).companyId(137L).code("ADJ-" + id).transaction("ADJ-OUT")
                .transType("ADJ-OUT").transCode("IN008").type("AUDIT").refCode("AUDIT-10")
                .transDate(date).documentDate(date).currency("VND").exchangeRate(BigDecimal.ONE).status(status).build());
        em.persist(InvTransaction.builder().id(id + 1000).companyId(137L).invHeaderId(id).itemId(12L)
                .siteId(2L).warehouseId(3L).lotId(14L).refId(11L).refType(refType).refHeaderCode("AUDIT-10")
                .quantity(BigDecimal.valueOf(quantity)).unit("KG").status(5).build());
    }
}
