package com.xdp.inv.repository;

import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistoryAction;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ItemExchangeSnapshotRepositoryTest {

    @Test
    void snapshotDeleteParsesRealMappingAndRequiresCompanyItemAndExactRowIds() throws Exception {
        var method = ItemExchangeRepo.class.getMethod("removeConfigurationByIds", Long.class, Set.class, Set.class);
        String hql = method.getAnnotation(Query.class).value();
        assertThat(hql).contains("DELETE ItemExchange e", "e.companyId = :companyId",
                "e.itemId IN :itemIds", "e.id IN :ids");
        assertThat(method.getAnnotation(Modifying.class).flushAutomatically()).isTrue();
        assertThat(method.getAnnotation(Modifying.class).clearAutomatically()).isFalse();
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            try (var factory = new MetadataSources(registry).addAnnotatedClass(ItemExchange.class)
                    .addAnnotatedClass(ItemExchangeHistory.class)
                    .buildMetadata().buildSessionFactory(); var session = factory.openSession()) {
                var historyType = factory.getMetamodel().entity(ItemExchangeHistory.class);
                assertThat(historyType.getAttribute("changeSource").getJavaType()).isEqualTo(String.class);
                assertThat(historyType.getAttribute("action").getJavaType()).isEqualTo(String.class);
                // Parse va bind voi mapping that; khong ket noi DB hay thuc thi DELETE.
                assertThatCode(() -> session.createMutationQuery(hql)
                        .setParameter("companyId", 137L)
                        .setParameter("itemIds", Set.of(693674585352448L))
                        .setParameter("ids", Set.of(693687281600769L)))
                        .doesNotThrowAnyException();
                assertThatCode(() -> session.createSelectionQuery("""
                                FROM ItemExchangeHistory h
                                WHERE h.companyId = :companyId AND h.itemExchangeId = :exchangeId
                                  AND h.action = :action
                                """, ItemExchangeHistory.class)
                        .setParameter("companyId", 137L)
                        .setParameter("exchangeId", 693687281600769L)
                        .setParameter("action", ItemExchangeHistoryAction.DELETE.name()))
                        .doesNotThrowAnyException();
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
