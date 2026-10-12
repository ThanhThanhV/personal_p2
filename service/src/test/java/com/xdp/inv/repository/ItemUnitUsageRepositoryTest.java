package com.xdp.inv.repository;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemUnitUsageRepository.Source;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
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
    void oneQueryParsesRealMappingsAndReturnsBoundedDocumentAndSevenFlagsForMultipleItems() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> entity : List.of(Item.class, InvHeader.class, InvTransaction.class,
                    ItemSite.class, ItemSiteHistory.class, ItemWarehouse.class, ItemWarehouseHistory.class,
                    LotMaster.class, LotHistory.class, ItemWarehouseAllocation.class)) {
                metadata.addAnnotatedClass(entity);
            }
            // Parse HQL/mapping thật; không kết nối DB, tạo schema hay dùng H2.
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                EntityManager manager = mock(EntityManager.class);
                when(manager.createQuery(anyString(), eq(Object[].class))).thenAnswer(invocation -> {
                    String hql = invocation.getArgument(0);
                    assertThat(hql).contains("i.companyId = :companyId", "i.id IN :itemIds", "LIMIT 1")
                            .doesNotContain("r.status", "r.state", "available", "onHand", "quantity", "r.unit");
                    TypedQuery<Object[]> real = session.createQuery(hql, Object[].class);
                    return mock(TypedQuery.class, call -> {
                        String method = call.getMethod().getName();
                        if (method.equals("getResultList")) {
                            assertThat(real.getParameterValue("companyId")).isEqualTo(10L);
                            assertThat(new java.util.HashSet<>((java.util.Collection<?>) real.getParameterValue("itemIds")))
                                    .isEqualTo(Set.of(100L, 101L));
                            assertThat(real.getParameterValue("statuses")).isEqualTo(List.of(1, 2, 5));
                            return List.of(new Object[]{100L, "GR-001", 1, true, true, true, true, true, true, true},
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
                assertThat(result.get(100L).headerCode()).isEqualTo("GR-001");
                assertThat(result.get(100L).status()).isEqualTo(1);
                assertThat(result.get(101L).storageSources()).isEmpty();
                assertThat(result.get(101L).headerCode()).isNull();
                verify(manager, times(1)).createQuery(anyString(), eq(Object[].class));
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
            for (Class<?> entity : List.of(Item.class, ItemWarehouse.class, LotMaster.class, Warehouse.class)) {
                metadata.addAnnotatedClass(entity);
            }
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                EntityManager manager = mock(EntityManager.class);
                when(manager.createQuery(anyString(), eq(Object[].class))).thenAnswer(invocation -> {
                    String hql = invocation.getArgument(0);
                    assertThat(hql).contains("i.companyId = :companyId", "i.id IN :itemIds",
                            "r.companyId = i.companyId", "l.companyId = i.companyId",
                            "w.companyId = r.companyId", "r.onHand <> 0", "SELECT r.allocated",
                            "l.available <> 0", "LIMIT 1")
                            .doesNotContain("SUM(", "COUNT(", "r.status", "l.status");
                    TypedQuery<Object[]> real = session.createQuery(hql, Object[].class);
                    return mock(TypedQuery.class, call -> {
                        if (call.getMethod().getName().equals("getResultList")) {
                            assertThat(real.getParameterValue("companyId")).isEqualTo(10L);
                            assertThat(new java.util.HashSet<>((java.util.Collection<?>) real.getParameterValue("itemIds")))
                                    .isEqualTo(Set.of(100L, 101L, 102L));
                            return List.of(new Object[]{100L, "WH-01", new java.math.BigDecimal("-2"),
                                            new java.math.BigDecimal("1.250000"),
                                            "LOT-01", new java.math.BigDecimal("3")},
                                    new Object[]{101L, null, null, null, null, null},
                                    new Object[]{102L, null, null, null, "LOT-02", java.math.BigDecimal.ONE});
                        }
                        if (call.getMethod().getName().equals("setParameter")) {
                            call.getMethod().invoke(real, call.getArguments());
                            return call.getMock();
                        }
                        return call.getMethod().invoke(real, call.getArguments());
                    });
                });
                var balances = new ItemUnitUsageRepository(manager)
                        .findBlockingStock(10L, Set.of(100L, 101L, 102L));
                assertThat(balances).containsOnlyKeys(100L, 102L);
                assertThat(balances.get(100L).onHand()).isEqualByComparingTo("-2");
                assertThat(balances.get(100L).allocated()).isEqualByComparingTo("1.250000");
                assertThat(balances.get(100L).available()).isEqualByComparingTo("3");
                assertThat(balances.get(102L).lotCode()).isEqualTo("LOT-02");
                assertThat(balances.get(102L).allocated()).isNull();
                verify(manager, times(1)).createQuery(anyString(), eq(Object[].class));
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
