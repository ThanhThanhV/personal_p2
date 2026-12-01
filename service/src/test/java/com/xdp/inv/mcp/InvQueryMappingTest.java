package com.xdp.inv.mcp;

import com.xdp.inv.mcp.repository.InvDocumentLineRepository;
import com.xdp.inv.mcp.repository.InvLotQueryRepository;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Cùng cách kiểm JPQL của repository hiện hữu: mapping thật, không JDBC/DDL/H2.
 */
class InvQueryMappingTest {
    @Test
    void pagedLotAndDocumentQueriesMatchActualHibernateEntities() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();
        try {
            MetadataSources metadata = new MetadataSources(registry)
                    .addAnnotatedClass(InvTransaction.class).addAnnotatedClass(LotMaster.class);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                int queries = 0;
                for (Class<?> repository : List.of(InvDocumentLineRepository.class,
                        InvLotQueryRepository.class)) {
                    for (Method method : repository.getDeclaredMethods()) {
                        Query query = method.getAnnotation(Query.class);
                        assertThat(query).isNotNull();
                        assertThat(query.value()).doesNotContainPattern(
                                "(?<![\\w.])(?:select|from|where|and|or|is|not|in|order|by|asc|desc|nulls|last|count|null|true|false)\\b"
                        );
                        assertThatCode(() -> session.createQuery(query.value()))
                                .as(repository.getSimpleName() + "." + method.getName()).doesNotThrowAnyException();
                        queries++;
                    }
                }
                assertThat(queries).isEqualTo(3);
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
