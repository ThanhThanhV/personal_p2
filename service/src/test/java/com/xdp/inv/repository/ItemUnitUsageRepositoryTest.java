package com.xdp.inv.repository;

import com.xdp.inv.model.*;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.repository.ItemUnitUsageRepository.Source;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import com.xdp.inv.repository.ItemUnitUsageRepository.StockBalance;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ItemUnitUsageRepositoryTest {

    @Test
    void gettersOnlyReturnActiveItemsAndValidationReadersKeepActualStatus() throws Exception {
        for (String method : List.of("getItemDTOByIds", "getItemDTOByCodes")) {
            String hql = ItemRepo.class.getMethod(method, Long.class, Set.class)
                    .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();
            assertThat(hql).contains("it.companyId = :companyId", "it.status = 1");
        }
        for (String method : List.of("findItemDTOByIds", "findItemDTOByCodes")) {
            String hql = ItemRepo.class.getMethod(method, Long.class, Set.class)
                    .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();
            assertThat(hql).contains("it.companyId = :companyId", "it.status")
                    .doesNotContain("it.status = 1");
        }
    }

    @Test
    void nativeBatchReturnsEveryRequestedItemAndPreservesDocumentPriorityAndSevenHistoryFlags() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> entity : List.of(InvHeader.class, InvTransaction.class,
                    ItemSite.class, ItemSiteHistory.class, ItemWarehouse.class, ItemWarehouseHistory.class,
                    LotMaster.class, LotHistory.class, ItemWarehouseAllocation.class,
                    InvAudit.class, InvAuditDetail.class, WmsRequestHeader.class, WmsRequestLine.class,
                    WmsTask.class, WmsTaskLine.class)) {
                metadata.addAnnotatedClass(entity);
            }
            // Kiểm tra binding Hibernate thực; không kết nối DB hoặc nạp entity danh mục.
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                EntityManager manager = mock(EntityManager.class);
                when(manager.createNativeQuery(anyString(), eq(Object[].class))).thenAnswer(invocation -> {
                    String hql = invocation.getArgument(0);
                    assertThat(hql).contains("jsonb_array_elements_text(CAST(:itemIds AS jsonb))", "FROM requested i",
                                    "t.company_id = :companyId", "r.company_id = :companyId", "LIMIT 1", "COALESCE(",
                                    "inv_audit_detail", "wms_request_line", "wms_task_line", "h.status IN :statuses", "LEFT JOIN LATERAL",
                                    "invDoc.code IS NULL AND auditDoc.code IS NULL AND requestDoc.code IS NULL")
                            .doesNotContain("FROM item ", "JOIN item ", "r.status", "r.state", "available", "on_hand", "quantity", "r.unit");
                    Query real = session.createNativeQuery(hql, Object[].class);
                    return mock(Query.class, call -> {
                        String method = call.getMethod().getName();
                        if (method.equals("getResultList")) {
                            assertThat(real.getParameterValue("companyId")).isEqualTo(10L);
                            assertThat(real.getParameterValue("itemIds")).isEqualTo("[100,101]");
                            assertThat(new HashSet<>((Collection<?>) real.getParameterValue("unitItemIds")))
                                    .isEqualTo(Set.of(100L, 101L));
                            assertThat(real.getParameterValue("checkStorage")).isEqualTo(true);
                            assertThat(real.getParameterValue("statuses")).isEqualTo(List.of(1, 2, 5));
                            return List.of(new Object[]{100L, "REQ-GR-DRAFT", 5, true, true, true, true, true, true, true},
                                    new Object[]{101L, null, null, false, false, false, false, false, false, false});
                        }
                        if (method.equals("setParameter")) {
                            call.getMethod().invoke(real, call.getArguments());
                            return call.getMock();
                        }
                        return call.getMethod().invoke(real, call.getArguments());
                    });
                });
                Map<Long, Usage> result = new ItemUnitUsageRepository(manager)
                        .findUsage(10L, Set.of(100L, 101L), Set.of(100L, 101L));
                assertThat(result.get(100L).storageSources()).containsExactly(Source.values());
                assertThat(result.get(100L).headerCode()).isEqualTo("REQ-GR-DRAFT");
                assertThat(result.get(100L).status()).isEqualTo(5);
                assertThat(result.get(101L).storageSources()).isEmpty();
                assertThat(result.get(101L).headerCode()).isNull();
                verify(manager, times(1)).createNativeQuery(anyString(), eq(Object[].class));
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void emptyBatchDoesNotCallDatabase() {
        EntityManager manager = mock(EntityManager.class);
        assertThat(new ItemUnitUsageRepository(manager).findUsage(10L, Set.of(), Set.of())).isEmpty();
        verifyNoInteractions(manager);
    }

    @Test
    void stockQueryParsesTenantScopedMappingsAndKeepsWarehouseAndLotBalancesSeparate() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> entity : List.of(ItemWarehouse.class, LotMaster.class)) {
                metadata.addAnnotatedClass(entity);
            }
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                EntityManager manager = mock(EntityManager.class);
                when(manager.createNativeQuery(anyString(), eq(Object[].class))).thenAnswer(invocation -> {
                    String hql = invocation.getArgument(0);
                    assertThat(hql).contains("FROM requested i", "r.company_id = :companyId", "l.company_id = :companyId",
                                    "r.on_hand <> 0 OR r.allocated <> 0", "r.warehouse_id", "LEFT JOIN LATERAL",
                                    "l.available <> 0", "LIMIT 1")
                            .doesNotContain("FROM item ", "JOIN warehouse ", "SUM(", "COUNT(", "r.status", "l.status");
                    Query real = session.createNativeQuery(hql, Object[].class);
                    return mock(Query.class, call -> {
                        if (call.getMethod().getName().equals("getResultList")) {
                            assertThat(real.getParameterValue("companyId")).isEqualTo(10L);
                            assertThat(real.getParameterValue("itemIds")).isEqualTo("[100,101,102,103]");
                            return List.of(new Object[]{100L, 20L, new BigDecimal("-2"),
                                            new BigDecimal("1.250000"),
                                            "LOT-01", new BigDecimal("3")},
                                    new Object[]{101L, null, null, null, null, null},
                                    new Object[]{102L, null, null, null, "LOT-02", BigDecimal.ONE},
                                    new Object[]{103L, 21L, BigDecimal.ZERO, BigDecimal.TEN, null, null});
                        }
                        if (call.getMethod().getName().equals("setParameter")) {
                            call.getMethod().invoke(real, call.getArguments());
                            return call.getMock();
                        }
                        return call.getMethod().invoke(real, call.getArguments());
                    });
                });
                Map<Long, StockBalance> balances = new ItemUnitUsageRepository(manager)
                        .findBlockingStock(10L, Set.of(100L, 101L, 102L, 103L));
                assertThat(balances).containsOnlyKeys(100L, 102L, 103L);
                assertThat(balances.get(100L).warehouseId()).isEqualTo(20L);
                assertThat(balances.get(100L).warehouseCode()).isNull();
                assertThat(balances.get(100L).onHand()).isEqualByComparingTo("-2");
                assertThat(balances.get(100L).allocated()).isEqualByComparingTo("1.250000");
                assertThat(balances.get(100L).available()).isEqualByComparingTo("3");
                assertThat(balances.get(102L).lotCode()).isEqualTo("LOT-02");
                assertThat(balances.get(102L).allocated()).isNull();
                assertThat(balances.get(103L).onHand()).isZero();
                assertThat(balances.get(103L).allocated()).isEqualByComparingTo("10");
                verify(manager, times(1)).createNativeQuery(anyString(), eq(Object[].class));
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
