package com.xdp.inv.repository;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;

/** Parse JPQL bằng mapping thật, không tạo DB hoặc kết nối datasource runtime. */
class GiDoReferenceQueryTest {
    @Test
    void finalLinesUsageAndReservationOwnerQueriesMatchHibernateMappings() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> entity : List.of(InvHeader.class, InvTransaction.class,
                    ItemWarehouseAllocation.class, WmsRequestHeader.class)) {
                metadata.addAnnotatedClass(entity);
            }
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                for (Class<?> repository : List.of(InvTransactionRepo.class, ItemWarehouseAllocationRepo.class)) {
                    for (Method method : repository.getDeclaredMethods()) {
                        if (Set.of("streamGiDoLines", "streamOtherGiDoUsage", "streamGiDoHoldDetails",
                                        "streamOtherGiDoDrafts")
                                .contains(method.getName())) {
                            String hql = method.getAnnotation(Query.class).value();
                            assertThatCode(() -> session.createQuery(hql)).as(method.getName())
                                    .doesNotThrowAnyException();
                        }
                    }
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
