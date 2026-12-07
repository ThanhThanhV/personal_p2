package com.xdp.inv.repository;

import com.xdp.inv.mcp.repository.InvDocumentLineRepository;
import com.xdp.inv.mcp.repository.InvLotQueryRepository;
import com.xdp.inv.mcp.repository.InvReferenceQueryRepository;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostgreSQL dùng một lần, schema UUID; xác minh DB/data_directory trước mọi DDL, không đọc schema runtime.
 */
@EnabledIfEnvironmentVariable(named = "INV_MCP_POSTGRES_TEST", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InvMcpQueryPostgresTest {
    private String url;
    private String schema;
    private StandardServiceRegistry registry;
    private SessionFactory factory;

    @BeforeAll
    void start() throws Exception {
        url = System.getenv("INV_MCP_TEST_URL");
        assertThat(url).matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/inv_mcp_query_test\\?stringtype=unspecified");
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery(
                    "SELECT current_database(),current_setting('data_directory')")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("inv_mcp_query_test");
                assertThat(Path.of(result.getString(2)).toRealPath())
                        .isEqualTo(Path.of(System.getenv("INV_MCP_TEST_DATA_DIRECTORY")).toRealPath());
            }
            schema = "inv_mcp_" + UUID.randomUUID().toString().replace("-", "");
            statement.execute("CREATE SCHEMA " + schema);
        }
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", url)
                .applySetting("hibernate.connection.username", "postgres")
                .applySetting("hibernate.connection.password", "")
                .applySetting("hibernate.default_schema", schema)
                .applySetting("hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl")
                .applySetting("hibernate.hbm2ddl.auto", "create-only").build();
        factory = new MetadataSources(registry).addAnnotatedClass(InvHeader.class)
                .addAnnotatedClass(InvTransaction.class).addAnnotatedClass(LotMaster.class)
                .buildMetadata().buildSessionFactory();
    }

    @AfterAll
    void stop() throws Exception {
        if (factory != null) {
            factory.close();
        }
        if (registry != null) {
            StandardServiceRegistryBuilder.destroy(registry);
        }
        if (schema != null) {
            // schema sinh tại start sau guard, chỉ xóa đúng schema test UUID này.
            assertThat(schema).matches("inv_mcp_[a-f0-9]{32}");
            try (Connection connection = connection(); Statement statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    @Test
    void nullableExpiryFiltersExecuteDataAndDerivedCountWithUnspecifiedStringType() {
        try (Session session = factory.openSession()) {
            session.beginTransaction();
            try {
                lot(session, 1L, 137L, 10L, 20L, "2026-12-15T00:00:00Z", "2.123456");
                lot(session, 2L, 137L, 10L, 20L, "2026-12-20T00:00:00Z", "3");
                lot(session, 3L, 137L, 10L, 21L, null, "4");
                lot(session, 4L, 137L, 11L, 20L, "2026-12-15T00:00:00Z", "99");
                lot(session, 5L, 999L, 10L, 20L, "2026-12-15T00:00:00Z", "99");
                lot(session, 6L, 137L, 10L, 20L, "2026-12-15T00:00:00Z", "0");
                session.flush();
                InvLotQueryRepository repository = new JpaRepositoryFactory(session)
                        .getRepository(InvLotQueryRepository.class);
                Instant from = Instant.parse("2026-12-01T00:00:00Z");
                Instant to = Instant.parse("2026-12-31T00:00:00Z");
                for (boolean lower : List.of(false, true)) {
                    for (boolean upper : List.of(false, true)) {
                        Page<LotMaster> page = repository.search(137L, Set.of(10L), Set.of(30L), Set.of(0L), true,
                                lower ? from : null, upper ? to : null, true, PageRequest.of(0, 1));
                        assertThat(page.getContent()).extracting(LotMaster::getId).containsExactly(1L);
                        assertThat(page.getContent().getFirst().getAvailable()).isEqualByComparingTo("2.123456");
                        assertThat(page.getTotalElements()).isEqualTo(lower || upper ? 2 : 3);
                    }
                }
                assertThat(repository.search(137L, Set.of(10L), Set.of(30L), Set.of(21L), false,
                        null, null, true, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(1);
                assertThat(repository.search(137L, Set.of(10L), Set.of(30L), Set.of(20L), false,
                        null, null, false, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(3);
                assertThat(repository.search(137L, Set.of(10L), Set.of(30L), Set.of(0L), true,
                                Instant.parse("2026-12-15T00:00:00Z"), to, true, PageRequest.of(0, 1))
                        .getContent()).extracting(LotMaster::getId).containsExactly(2L);
                assertThat(repository.search(137L, Set.of(10L), Set.of(30L), Set.of(0L), true,
                                null, Instant.parse("2026-12-15T00:00:00Z"), true, PageRequest.of(0, 1))
                        .getContent()).extracting(LotMaster::getId).containsExactly(1L);
            } finally {
                session.getTransaction().rollback();
            }
        }
    }

    @Test
    void referenceCountAndPagingExcludeOtherTenantsSitesAndWholeMixedScopeDocuments() {
        try (Session session = factory.openSession()) {
            session.beginTransaction();
            try {
                for (long id : List.of(1L, 2L, 3L, 4L, 5L)) {
                    header(session, id, id == 4 ? 999L : 137L);
                }
                line(session, 11L, 137L, 1L, 10L, 20L, null, null, "GR-1");
                line(session, 12L, 137L, 1L, 10L, 20L, null, null, "GR-1");
                line(session, 21L, 137L, 2L, 10L, 20L, null, null, "GR-1");
                line(session, 31L, 137L, 3L, 10L, 20L, 11L, 21L, "GR-1");
                line(session, 41L, 999L, 4L, 10L, 20L, null, null, "GR-1");
                line(session, 51L, 137L, 5L, 10L, 20L, null, 21L, "GR-1");
                session.flush();
                JpaRepositoryFactory repositories = new JpaRepositoryFactory(session);
                InvReferenceQueryRepository references = repositories.getRepository(InvReferenceQueryRepository.class);
                Page<InvHeader> first = references.receipts(137L, "GR-1", Set.of(10L), Set.of(0L), true,
                        PageRequest.of(0, 1));
                assertThat(first.getTotalElements()).isEqualTo(2);
                assertThat(first.getContent()).extracting(InvHeader::getId).containsExactly(2L);
                assertThat(references.receipts(137L, "GR-1", Set.of(10L), Set.of(20L), false,
                        PageRequest.of(1, 1)).getContent()).extracting(InvHeader::getId).containsExactly(1L);
                assertThat(references.receipts(137L, "GR-1", Set.of(10L, 11L), Set.of(0L), true,
                        PageRequest.of(0, 1)).getTotalElements()).isEqualTo(3);
                assertThat(references.receipts(137L, "MISSING", Set.of(10L), Set.of(0L), true,
                        PageRequest.of(0, 1)).getTotalElements()).isZero();
                Page<InvHeader> beyondLast = references.receipts(137L, "GR-1", Set.of(10L), Set.of(0L), true,
                        PageRequest.of(9, 1));
                assertThat(beyondLast.getContent()).isEmpty();
                assertThat(beyondLast.getTotalElements()).isEqualTo(2);
                InvDocumentLineRepository lines = repositories.getRepository(InvDocumentLineRepository.class);
                assertThat(lines.findLines(137L, 1L, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(2);
                assertThat(lines.countOutsideSites(137L, 3L, Set.of(10L))).isEqualTo(1);
                assertThat(lines.countOutsideSites(137L, 3L, Set.of(10L, 11L))).isZero();
                assertThat(lines.countOutsideSites(137L, 5L, Set.of(10L, 11L))).isEqualTo(1);
            } finally {
                session.getTransaction().rollback();
            }
        }
    }

    private Connection connection() throws Exception {
        return DriverManager.getConnection(url, "postgres", "");
    }

    private void lot(Session session, Long id, Long companyId, Long siteId, Long warehouseId,
                     String expiry, String available) {
        session.persist(LotMaster.builder().id(id).companyId(companyId).status(1).isNew(true)
                .code("LOT-" + id).itemId(30L).siteId(siteId).warehouseId(warehouseId).unit("KG")
                .available(new BigDecimal(available)).expiredDate(expiry == null ? null : Instant.parse(expiry))
                .build());
    }

    private void header(Session session, Long id, Long companyId) {
        Instant date = Instant.parse("2026-12-01T00:00:00Z");
        session.persist(InvHeader.builder().id(id).companyId(companyId).status(2).isNew(true)
                .code("INV-" + id).transaction("GR").transCode("GR-PO").transType("GR-PO")
                .currency("VND").documentDate(date).transDate(date).build());
    }

    private void line(Session session, Long id, Long companyId, Long headerId, Long siteId, Long warehouseId,
                      Long toSiteId, Long toWarehouseId, String grCode) {
        session.persist(InvTransaction.builder().id(id).companyId(companyId).status(1).isNew(true)
                .invHeaderId(headerId).itemId(30L).siteId(siteId).warehouseId(warehouseId)
                .toSiteId(toSiteId).toWarehouseId(toWarehouseId).refHeaderCode(grCode).unit("KG")
                .quantity(BigDecimal.ONE).build());
    }
}
