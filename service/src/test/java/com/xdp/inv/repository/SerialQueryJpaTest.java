package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.dto.response.SerialTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.custom.SerialQueryCustomRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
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
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:serial_query;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // H2 in-memory starts empty; create only, never issue DROP at startup/shutdown.
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false",
        "TZ=Asia/Ho_Chi_Minh"
})
@Import(SerialQueryCustomRepo.class)
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class SerialQueryJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE,
                    classes = {SerialRepo.class, SerialTransactionRepo.class}),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!SerialRepo|SerialTransactionRepo).*"))
    static class TestApplication {
    }

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private SerialRepo serialRepository;

    @Autowired
    private SerialTransactionRepo transactionRepository;

    @Autowired
    private SerialQueryCustomRepo serialQueryRepository;

    @Test
    void queryTraDayDuCodeNameVaChayDuocBoLoc() {
        seedData();
        PageRequest pageable = PageRequest.of(0, 20);

        SerialFilter summaryFilter = SerialFilter.builder()
                .keyword("sup-001")
                .state(" active ")
                .sourceType("SUPPLIER")
                .itemIds(List.of(40L))
                .lotIds(List.of(50L))
                .siteIds(List.of(10L))
                .warehouseIds(List.of(20L))
                .locationIds(List.of(30L))
                .inStock(true)
                .reserved(false)
                .build();
        Page<SerialSummaryResponse> summaries = serialQueryRepository.search(
                137L, summaryFilter, pageable);

        assertThat(summaries).hasSize(1);
        SerialSummaryResponse summary = summaries.getContent().getFirst();
        assertThat(summary.getItemName()).isEqualTo("Điện thoại A");
        assertThat(summary.getSiteName()).isEqualTo("Chi nhánh Hà Nội");
        assertThat(summary.getWarehouseName()).isEqualTo("Kho Hà Nội");
        assertThat(summary.getLocationCode()).isEqualTo("A-01-01");
        assertThat(summary.getLocationName()).isEqualTo("Kệ A - Tầng 01");

        SerialDetailsView details = serialRepository
                .findDetailsView(137L, 70L).orElseThrow();
        assertThat(details.getItemId()).isEqualTo(40L);
        assertThat(details.getItemCode()).isEqualTo("PHONE-001");
        assertThat(details.getItemName()).isEqualTo("Điện thoại A");
        assertThat(details.getLotCode()).isEqualTo("LOT-001");
        assertThat(details.getSiteId()).isEqualTo(10L);
        assertThat(details.getSiteCode()).isEqualTo("HN");
        assertThat(details.getSiteName()).isEqualTo("Chi nhánh Hà Nội");
        assertThat(details.getWarehouseId()).isEqualTo(20L);
        assertThat(details.getWarehouseCode()).isEqualTo("WH-HN");
        assertThat(details.getWarehouseName()).isEqualTo("Kho Hà Nội");
        assertThat(details.getLocationId()).isEqualTo(30L);
        assertThat(details.getLocationCode()).isEqualTo("A-01-01");
        assertThat(details.getLocationName()).isEqualTo("Kệ A - Tầng 01");

        SerialFilter headerFilter = SerialFilter.builder()
                .keyword("gr-001")
                .transactionIds(List.of(80L))
                .headerId(60L)
                .state("ACTIVE")
                .sourceType("supplier")
                .itemIds(List.of(40L))
                .lotIds(List.of(50L))
                .siteIds(List.of(10L))
                .warehouseIds(List.of(20L))
                .locationIds(List.of(30L))
                .inStock(true)
                .reserved(false)
                .transaction("GR")
                .transType("GR-PO")
                .historyState("ACTIVE")
                .headerStatus(1)
                .fromDate(Instant.parse("2026-09-01T00:00:00Z"))
                .toDate(Instant.parse("2026-09-30T23:59:59Z"))
                .build();
        Page<SerialByHeaderResponse> byHeader = serialQueryRepository.searchByHeader(
                137L, headerFilter, pageable);
        assertThat(byHeader).hasSize(1);
        SerialByHeaderResponse headerSerial = byHeader.getContent().getFirst();
        assertThat(headerSerial.getHeaderCode()).isEqualTo("GR-001");
        assertThat(headerSerial.getItemId()).isEqualTo(40L);
        assertThat(headerSerial.getItemCode()).isEqualTo("PHONE-001");
        assertThat(headerSerial.getItemName()).isEqualTo("Điện thoại A");
        assertThat(headerSerial.getSiteId()).isEqualTo(10L);
        assertThat(headerSerial.getSiteCode()).isEqualTo("HN");
        assertThat(headerSerial.getSiteName()).isEqualTo("Chi nhánh Hà Nội");
        assertThat(headerSerial.getWarehouseId()).isEqualTo(20L);
        assertThat(headerSerial.getWarehouseCode()).isEqualTo("WH-HN");
        assertThat(headerSerial.getWarehouseName()).isEqualTo("Kho Hà Nội");
        assertThat(headerSerial.getLocationId()).isEqualTo(30L);
        assertThat(headerSerial.getLocationCode()).isEqualTo("A-01-01");
        assertThat(headerSerial.getLocationName()).isEqualTo("Kệ A - Tầng 01");

        List<SerialTransactionResponse> history = transactionRepository
                .getTransactionBySerialId(137L, 70L);
        assertThat(history).hasSize(1);
        SerialTransactionResponse detailHistory = history.getFirst();
        assertThat(detailHistory.getItemId()).isEqualTo(40L);
        assertThat(detailHistory.getItemCode()).isEqualTo("PHONE-001");
        assertThat(detailHistory.getItemName()).isEqualTo("Điện thoại A");
        assertThat(detailHistory.getSiteId()).isEqualTo(10L);
        assertThat(detailHistory.getSiteCode()).isEqualTo("HN");
        assertThat(detailHistory.getSiteName()).isEqualTo("Chi nhánh Hà Nội");
        assertThat(detailHistory.getWarehouseId()).isEqualTo(20L);
        assertThat(detailHistory.getWarehouseCode()).isEqualTo("WH-HN");
        assertThat(detailHistory.getWarehouseName()).isEqualTo("Kho Hà Nội");
        assertThat(detailHistory.getLocationId()).isEqualTo(30L);
        assertThat(detailHistory.getLocationCode()).isEqualTo("A-01-01");
        assertThat(detailHistory.getLocationName()).isEqualTo("Kệ A - Tầng 01");
    }

    @Test
    void queryHoTroChonNhieuTrangThaiNguonVaLoaiGiaoDich() {
        seedData();
        PageRequest pageable = PageRequest.of(0, 20);

        SerialFilter summaryFilter = SerialFilter.builder()
                .state("DRAFT")
                .states(List.of(" active ", "ACTIVE"))
                .sourceType("system")
                .sourceTypes(List.of(" SUPPLIER ", "supplier"))
                .lifecycleStatuses(List.of("reserved", " in_stock "))
                .build();

        Page<SerialSummaryResponse> summaries = serialQueryRepository.search(
                137L, summaryFilter, pageable);

        assertThat(summaryFilter.getStates()).containsExactly("DRAFT", "ACTIVE");
        assertThat(summaryFilter.getSourceTypes()).containsExactly("system", "supplier");
        assertThat(summaryFilter.getLifecycleStatuses())
                .containsExactly("RESERVED", "IN_STOCK");
        assertThat(summaries).hasSize(1);
        assertThat(summaries.getContent().getFirst().getLifecycleStatus()).isEqualTo("IN_STOCK");

        SerialFilter historyFilter = SerialFilter.builder()
                .transaction("GI")
                .transactions(List.of(" gr "))
                .transType("GI-RET")
                .transTypes(List.of(" gr-po "))
                .historyState("DRAFT")
                .historyStates(List.of(" active "))
                .headerStatus(0)
                .headerStatuses(List.of(1))
                .build();

        Page<SerialByHeaderResponse> histories = serialQueryRepository.searchByHeader(
                137L, historyFilter, pageable);

        assertThat(histories).hasSize(1);
        assertThat(histories.getContent().getFirst().getHeaderCode()).isEqualTo("GR-001");
    }

    @Test
    void queryLocDungVongDoiDaXuatVaDuLieuKhongNhatQuan() {
        seedData();
        entityManager.persist(InvHeader.builder()
                .id(61L).companyId(137L).code("GI-001").transCode("GI")
                .transType("GI").transaction("GI").type("OUT")
                .transDate(Instant.parse("2026-09-11T03:00:00Z"))
                .documentDate(Instant.parse("2026-09-11T03:00:00Z"))
                .currency("VND").exchangeRate(BigDecimal.ONE).status(1).build());
        entityManager.persist(Serial.builder()
                .id(75L).companyId(137L).itemId(40L).itemCode("PHONE-001")
                .serialCode("SERIAL-OUT").sourceType("system")
                .sourceTransactionId(85L).state("ACTIVE").build());
        entityManager.persist(SerialTransaction.builder()
                .id(76L).companyId(137L).serialId(75L).itemId(40L).headerId(61L)
                .transactionId(85L).state("ACTIVE").quantity(BigDecimal.ONE).build());
        entityManager.persist(Serial.builder()
                .id(77L).companyId(137L).itemId(40L).itemCode("PHONE-001")
                .serialCode("SERIAL-BROKEN").sourceType("system")
                .sourceTransactionId(87L).state("ACTIVE").build());
        entityManager.persist(SerialTransaction.builder()
                .id(78L).companyId(137L).serialId(77L).itemId(40L).headerId(60L)
                .transactionId(87L).state("ACTIVE").quantity(BigDecimal.ONE).build());
        entityManager.flush();
        entityManager.clear();

        Page<SerialSummaryResponse> result = serialQueryRepository.search(
                137L,
                SerialFilter.builder()
                        .lifecycleStatuses(List.of("OUT_OF_STOCK", "INCONSISTENT"))
                        .build(),
                PageRequest.of(0, 20));

        assertThat(result).extracting(SerialSummaryResponse::getId)
                .containsExactlyInAnyOrder(75L, 77L);
    }

    @Test
    void keywordEscapeKyTuWildcardDeKhongMoRongPhamViTimKiem() {
        seedData();

        Page<SerialSummaryResponse> summaries = serialQueryRepository.search(
                137L,
                SerialFilter.builder().keyword("%").build(),
                PageRequest.of(0, 20));

        assertThat(summaries).isEmpty();
    }

    @Test
    void countQueryKhongFilterKhongCanJoinTonVaReservation() {
        seedData();

        Page<SerialSummaryResponse> secondPage = serialQueryRepository.search(
                137L,
                new SerialFilter(),
                PageRequest.of(1, 1));

        assertThat(secondPage).isEmpty();
        assertThat(secondPage.getTotalElements()).isEqualTo(1);
        assertThat(secondPage.getTotalPages()).isEqualTo(1);
    }

    @Test
    void keywordChiCoKhoangTrangDuocBoQua() {
        seedData();

        Page<SerialSummaryResponse> summaries = serialQueryRepository.search(
                137L,
                SerialFilter.builder().keyword("   ").build(),
                PageRequest.of(0, 20));

        assertThat(summaries).hasSize(1);
    }

    @Test
    void historyDraftKhongLamNhanBanDongTongHopSerial() {
        seedData();
        entityManager.persist(SerialTransaction.builder()
                .id(73L).companyId(137L).serialId(70L).itemId(40L).headerId(60L)
                .transactionId(81L).state(SerialState.DRAFT.getValue())
                .quantity(BigDecimal.ONE).build());
        entityManager.persist(SerialTransaction.builder()
                .id(74L).companyId(137L).serialId(70L).itemId(40L).headerId(60L)
                .transactionId(82L).state(SerialState.DRAFT.getValue())
                .quantity(BigDecimal.ONE).build());
        entityManager.flush();
        entityManager.clear();

        Page<SerialSummaryResponse> summaries = serialQueryRepository.search(
                137L,
                SerialFilter.builder().reserved(true).build(),
                PageRequest.of(0, 20));

        assertThat(summaries).hasSize(1);
        assertThat(summaries.getContent().getFirst().getId()).isEqualTo(70L);
        assertThat(summaries.getContent().getFirst().getReserved()).isTrue();
    }

    @Test
    void exportDungCungFilterVaHoTroDanhSachSerialDuocChon() {
        seedData();
        SerialFilter filter = SerialFilter.builder()
                .serialIds(List.of(70L))
                .state("active")
                .build();

        List<SerialSummaryResponse> summaries = serialQueryRepository.export(137L, filter);
        List<SerialByHeaderResponse> histories = serialQueryRepository.exportByHeader(
                137L,
                SerialFilter.builder().serialIds(List.of(70L)).headerId(60L).build());

        assertThat(summaries).extracting(SerialSummaryResponse::getId).containsExactly(70L);
        assertThat(histories).extracting(SerialByHeaderResponse::getHeaderCode)
                .containsExactly("GR-001");
    }

    private void seedData() {
        entityManager.persist(Site.builder()
                .id(10L).companyId(137L).code("HN").name("Chi nhánh Hà Nội").build());
        entityManager.persist(Warehouse.builder()
                .id(20L).companyId(137L).siteId(10L).code("WH-HN")
                .name("Kho Hà Nội").build());
        entityManager.persist(WarehouseLocation.builder()
                .id(30L).companyId(137L).warehouseId(20L).code("A-01-01")
                .name("Kệ A - Tầng 01").build());
        entityManager.persist(Item.builder()
                .id(40L).companyId(137L).code("PHONE-001").sku("PHONE-001")
                .name("Điện thoại A").build());
        entityManager.persist(LotMaster.builder()
                .id(50L).companyId(137L).siteId(10L).warehouseId(20L)
                .locationId(30L).itemId(40L).code("LOT-001").unit("EA").build());
        entityManager.persist(InvHeader.builder()
                .id(60L).companyId(137L).code("GR-001").transCode("GR")
                .transType("GR-PO").transaction("GR").type("IN")
                .transDate(Instant.parse("2026-09-10T03:00:00Z"))
                .documentDate(Instant.parse("2026-09-10T03:00:00Z"))
                .currency("VND").exchangeRate(BigDecimal.ONE).status(1).build());
        entityManager.persist(Serial.builder()
                .id(70L).companyId(137L).itemId(40L).itemCode("PHONE-001")
                .serialCode("SUP-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").sourceTransactionId(80L).state("ACTIVE").build());
        entityManager.persist(SerialInventory.builder()
                .id(71L).companyId(137L).serialId(70L).itemId(40L).lotId(50L)
                .siteId(10L).warehouseId(20L).locationId(30L)
                .state("AVAILABLE").quantity(BigDecimal.ONE).build());
        entityManager.persist(SerialTransaction.builder()
                .id(72L).companyId(137L).serialId(70L).itemId(40L).headerId(60L)
                .transactionId(80L).lotId(50L).siteId(10L).warehouseId(20L)
                .locationId(30L).state("ACTIVE").quantity(BigDecimal.ONE).build());
        entityManager.flush();
        entityManager.clear();
    }
}
