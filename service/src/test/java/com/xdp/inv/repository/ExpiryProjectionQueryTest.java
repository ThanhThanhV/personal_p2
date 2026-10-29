package com.xdp.inv.repository;

import com.xdp.inv.model.*;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.*;

/** Kiểm tra JPQL thật bằng metadata Hibernate, không kết nối DB hoặc dùng H2. */
class ExpiryProjectionQueryTest {
    @Test
    void dtoConstructorsAndDateAttributesMatchRealHibernateMetadata() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> type : List.of(Item.class, Category.class, InvHeader.class, InvTransaction.class,
                    LotMaster.class, Site.class, Warehouse.class, WarehouseLocation.class,
                    LotCatalog.class, LotBinding.class, ItemExpiryPolicyHistory.class, ItemWarehouse.class,
                    ItemLocation.class))
                metadata.addAnnotatedClass(type);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                    Session session = factory.openSession()) {
                int count = 0;
                for (Class<?> repository : List.of(ItemRepo.class, InvTransactionRepo.class, LotMasterRepo.class,
                        LotBindingRepo.class, ItemLocationRepo.class, ItemExpiryPolicyHistoryRepo.class)) {
                    for (Method method : repository.getDeclaredMethods()) {
                        Query query = method.getAnnotation(Query.class);
                        if (query == null || query.nativeQuery()
                                || !(repository == LotBindingRepo.class || repository == ItemExpiryPolicyHistoryRepo.class
                                        || query.value().contains("expiryManaged")
                                        || query.value().contains("manufacturedAt")
                                        || method.getName().equals("findPickingStocks")))
                            continue;
                        assertThatCode(() -> session.createQuery(query.value()))
                                .as("%s.%s", repository.getSimpleName(), method.getName()).doesNotThrowAnyException();
                        count++;
                    }
                }
                assertThat(count).isGreaterThanOrEqualTo(18);
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void nativeReceiptQueriesUseDatabaseColumnsAndAllItemSuggestsExposeExpiryPolicy() {
        for (Method method : InvTransactionRepo.class.getDeclaredMethods()) {
            Query query = method.getAnnotation(Query.class);
            if (query == null || !query.nativeQuery() || !query.value().contains("AS expiredAt"))
                continue;
            assertThat(query.value())
                    .contains("trans.expired_at AS expiredAt", "trans.manufactured_at AS manufacturedAt")
                    .doesNotContain("trans.expiredAt", "trans.manufacturedAt");
        }
        int suggests = 0;
        for (Method method : ItemRepo.class.getDeclaredMethods()) {
            if (!method.getGenericReturnType().getTypeName().contains("SuggestResponse"))
                continue;
            Query query = method.getAnnotation(Query.class);
            if (query == null)
                continue;
            String sql = query.value().toLowerCase(Locale.ROOT);
            assertThat(sql).as(method.getName()).contains("as expirymanaged", "as expirycalculationmethod",
                    "as expirydays", "as expirypolicyversion");
            suggests++;
        }
        assertThat(suggests).isEqualTo(12);
    }
}
