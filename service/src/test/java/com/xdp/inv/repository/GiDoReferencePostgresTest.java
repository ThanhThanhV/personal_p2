package com.xdp.inv.repository;

import com.xdp.inv.dto.projection.GiDoDraftReference;
import com.xdp.inv.dto.projection.GiDoHoldDetail;
import com.xdp.inv.dto.projection.GiDoIssueLine;
import com.xdp.inv.dto.projection.GiDoUsageSummary;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.query.SelectionQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.jpa.repository.Query;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Chạy nguyên query record trên PostgreSQL thật, schema UUID riêng; không dùng datasource ứng dụng/H2. */
@EnabledIfEnvironmentVariable(named = "DO_GI_TEST_PG_URL",
        matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/scm_do_gi_test")
class GiDoReferencePostgresTest {
    @Test
    void finalLinesUsageDraftsAndReservationOwnersRunWithRealPostgresTypesAndTenantScope() throws Exception {
        String url = System.getenv("DO_GI_TEST_PG_URL");
        if (url == null || !url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/scm_do_gi_test")) {
            throw new IllegalArgumentException("Only the isolated loopback database is allowed");
        }
        String schema = "inv_do_gi_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(url, "scm_do_gi_test", "");
             Statement sql = connection.createStatement()) {
            sql.execute("CREATE SCHEMA " + schema);
        }
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", url)
                .applySetting("hibernate.connection.username", "scm_do_gi_test")
                .applySetting("hibernate.connection.password", "")
                .applySetting("hibernate.connection.pool_size", 3)
                .applySetting("hibernate.default_schema", schema)
                .applySetting("hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class)
                .applySetting("hibernate.hbm2ddl.auto", "create-only")
                .applySetting("hibernate.hbm2ddl.halt_on_error", true).build();
        try {
            MetadataSources metadata = new MetadataSources(registry).addAnnotatedClass(InvHeader.class)
                    .addAnnotatedClass(InvTransaction.class).addAnnotatedClass(ItemWarehouseAllocation.class)
                    .addAnnotatedClass(WmsRequestHeader.class);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory()) {
                seed(url, schema);
                try (Session session = factory.openSession()) {
                    Transaction transaction = session.beginTransaction();
                    try {
                        SelectionQuery<GiDoIssueLine> lines = session.createSelectionQuery(query(InvTransactionRepo.class,
                                "streamGiDoLines", Long.class, Long.class), GiDoIssueLine.class);
                        assertThat(lines.setParameter("cid", 137L).setParameter("headerId", 100L).getResultList())
                                .singleElement().satisfies(line -> {
                                    assertThat(line.refId()).isEqualTo(200L);
                                    assertThat(line.quantity()).isEqualByComparingTo("10");
                                });
                        SelectionQuery<GiDoUsageSummary> usage = session.createSelectionQuery(query(InvTransactionRepo.class,
                                "streamOtherGiDoUsage", Long.class, Long.class, Set.class, Set.class), GiDoUsageSummary.class);
                        assertThat(usage.setParameter("cid", 137L).setParameter("headerId", 100L)
                                .setParameter("refIds", Set.of(200L)).setParameter("refCodes", Set.of("DO-001-1"))
                                .getResultList()).singleElement().satisfies(row ->
                                        assertThat(row.quantity()).isEqualByComparingTo("20"));
                        SelectionQuery<GiDoDraftReference> drafts = session.createSelectionQuery(query(InvTransactionRepo.class,
                                "streamOtherGiDoDrafts", Long.class, Long.class, Set.class), GiDoDraftReference.class);
                        assertThat(drafts.setParameter("cid", 137L).setParameter("headerId", 100L)
                                .setParameter("refIds", Set.of(200L)).getResultList())
                                .singleElement().extracting(GiDoDraftReference::headerCode).isEqualTo("GI-PENDING");
                        SelectionQuery<GiDoHoldDetail> holds = session.createSelectionQuery(query(ItemWarehouseAllocationRepo.class,
                                "streamGiDoHoldDetails", Long.class, Set.class), GiDoHoldDetail.class);
                        List<GiDoHoldDetail> details = holds.setParameter("cid", 137L)
                                .setParameter("stockIds", Set.of(500L)).getResultList();
                        assertThat(details).hasSize(3);
                        assertThat(details).filteredOn(row -> "GI".equals(row.type())).singleElement()
                                .extracting(GiDoHoldDetail::issueCode).isEqualTo("GI-PENDING");
                    } finally {
                        transaction.rollback();
                    }
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
            try (Connection connection = DriverManager.getConnection(url, "scm_do_gi_test", "");
                 Statement sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    private String query(Class<?> repository, String method, Class<?>... types) throws Exception {
        return repository.getMethod(method, types).getAnnotation(Query.class).value();
    }

    private void seed(String url, String schema) throws Exception {
        try (Connection connection = DriverManager.getConnection(url, "scm_do_gi_test", "");
             Statement sql = connection.createStatement()) {
            sql.execute("""
                    INSERT INTO %s.inv_header(id, company_id, code, trans_code, trans_type, transaction,
                        request_source_type, trans_date, document_date, currency, status, version)
                    VALUES (100,137,'GI-OWN','GI','GI-SO','GI','DIRECT',NOW(),NOW(),'VND',2,0),
                        (101,137,'GI-PENDING','GI','GI-SO','GI','DIRECT',NOW(),NOW(),'VND',5,0),
                        (102,137,'GI-CANCELLED','GI','GI-SO','GI','DIRECT',NOW(),NOW(),'VND',1,0),
                        (103,137,'GI-REVERSAL','GI','GI-SO','GI','DIRECT',NOW(),NOW(),'VND',1,0),
                        (104,137,'GI-RETURN','GI','GI-RET','GI','DIRECT',NOW(),NOW(),'VND',1,0),
                        (200,138,'GI-FOREIGN','GI','GI-SO','GI','DIRECT',NOW(),NOW(),'VND',1,0)
                    """.formatted(schema));
            sql.execute("UPDATE " + schema + ".inv_header SET ref_type='DOCUMENT-CANCEL',ref_code='GI-CANCELLED' WHERE id=103");
            sql.execute("""
                    INSERT INTO %s.inv_transaction(id, company_id, inv_header_id, item_id, site_id, warehouse_id,
                        ref_id, ref_code, ref_header_code, quantity, base_quantity, unit, status, version, use_manual_lot)
                    VALUES (1,137,100,10,20,30,200,'DO-001-1','DO-001',10,10,'PCS',1,0,false),
                        (2,137,101,10,20,30,200,'DO-001-1','DO-001',20,20,'PCS',1,0,false),
                        (3,137,102,10,20,30,200,'DO-001-1','DO-001',30,30,'PCS',1,0,false),
                        (4,137,104,10,20,30,200,'DO-001-1','DO-001',40,40,'PCS',1,0,false),
                        (5,138,200,10,20,30,200,'DO-001-1','DO-001',90,90,'PCS',1,0,false)
                    """.formatted(schema));
            sql.execute("""
                    INSERT INTO %s.item_warehouse_allocation(id, company_id, item_warehouse_id, item_id, site_id,
                        warehouse_id, type, header_id, transaction_id, reserved_quantity, executed_quantity,
                        remaining_quantity, state, status, version)
                    VALUES (600,137,500,10,20,30,'DO',201,200,30,0,30,'CONFIRMED',1,0),
                        (700,137,500,10,20,30,'SO',301,300,50,0,50,'HOLD',1,0),
                        (800,137,500,10,20,30,'GI',101,2,20,0,20,'HOLD',1,0),
                        (900,138,500,10,20,30,'SO',999,999,90,0,90,'HOLD',1,0),
                        (901,137,500,10,20,30,'SO',999,999,10,10,0,'RELEASED',1,0)
                    """.formatted(schema));
        }
    }
}
