package com.xdp.inv.repository;

import com.xdp.inv.model.*;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class InvTransactionUnwrittenHeaderQueryTest {
    @Test void projectionSnapshotDuocHibernateParseVoiMappingThatKhongCanDatabase() throws Exception {
        String hql = InvTransactionRepo.class.getMethod("findWithUnwrittenHeaders", Long.class, Set.class, Boolean.class)
                .getAnnotation(Query.class).value();
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            List.of(InvHeader.class, InvTransaction.class, Item.class, Site.class, Warehouse.class,
                    WarehouseLocation.class, LotMaster.class).forEach(metadata::addAnnotatedClass);
            try (var factory = metadata.buildMetadata().buildSessionFactory(); var session = factory.openSession()) {
                var query = session.createQuery(hql, InvTransactionDTO.class)
                        .setParameter("cid", 137L).setParameter("headerIds", Set.of(10L)).setParameter("stock", true);
                assertThat(query.getQueryString()).contains("LEFT JOIN InvHeader", "trans.companyId = :cid")
                        .doesNotContain("INNER JOIN InvHeader");
                assertThatCode(() -> query.setParameter("stock", null)).doesNotThrowAnyException();
            }
        } finally {
            org.hibernate.boot.registry.StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
