package com.xdp.inv.mcp;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.List;
import java.sql.Connection;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.hibernate.query.SelectionQuery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Cùng cách kiểm JPQL của repository hiện hữu: mapping thật, không JDBC/DDL/H2.
 */
class InvQueryMappingTest {
    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void nullableLotFiltersProduceTypedSqlForDataAndCount(boolean lower, boolean upper) {
        AtomicReference<String> sql = new AtomicReference<>();
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry).addAnnotatedClass(LotMaster.class);
            try (SessionFactory factory = metadata.buildMetadata().getSessionFactoryBuilder()
                    .applyStatementInspector(statement -> {
                        sql.set(statement);
                        throw new SqlCaptured();
                    }).build(); Session session = factory.withOptions().connection(mock(Connection.class))
                    .openSession()) {
                String hql = InvLotQueryRepository.class.getDeclaredMethods()[0].getAnnotation(Query.class).value();
                String count = "SELECT COUNT(lot) " + hql.substring(hql.indexOf("FROM LotMaster"),
                        hql.lastIndexOf("ORDER BY"));
                for (String source : List.of(hql, count)) {
                    SelectionQuery<?> query = session.createSelectionQuery(source);
                    query.setParameter("companyId", 137L);
                    query.setParameterList("siteIds", List.of(10L));
                    query.setParameterList("itemIds", List.of(30L));
                    query.setParameterList("warehouseIds", List.of(0L));
                    query.setParameter("allWarehouses", true);
                    query.setParameter("remainingOnly", true);
                    query.setParameter("expiryAfter", lower ? Instant.parse("2026-12-01T00:00:00Z") : null);
                    query.setParameter("expiry", upper ? Instant.parse("2026-12-31T00:00:00Z") : null);
                    assertThatThrownBy(query::getResultList).isInstanceOf(SqlCaptured.class);
                    assertThat(sql.get()).doesNotContainPattern("(?i)\\?\\s+IS\\s+NULL")
                            .containsPattern("(?i)CAST\\(\\? AS TIMESTAMP(?:\\(\\d+\\))? WITH TIME ZONE\\) IS NULL");
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private static final class SqlCaptured extends RuntimeException {
    }

    @Test
    void pagedLotAndDocumentQueriesMatchActualHibernateEntities() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();
        try {
            MetadataSources metadata = new MetadataSources(registry)
                    .addAnnotatedClass(InvTransaction.class).addAnnotatedClass(LotMaster.class)
                    .addAnnotatedClass(InvHeader.class);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                int queries = 0;
                for (Class<?> repository : List.of(InvDocumentLineRepository.class,
                        InvLotQueryRepository.class, InvReferenceQueryRepository.class)) {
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
                assertThat(queries).isEqualTo(4);
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
