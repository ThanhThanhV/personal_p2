package com.xdp.inv.repository;

import com.xdp.inv.model.*;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import jakarta.persistence.TypedQuery;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class InvTransactionUnwrittenHeaderQueryTest {
    @Test
    void projectionSnapshotDuocHibernateParseVoiMappingThatKhongCanDatabase() throws Exception {
        String hql =
                InvTransactionRepo.class.getMethod("findWithUnwrittenHeaders", Long.class, Set.class, Boolean.class)
                        .getAnnotation(Query.class).value();
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            List.of(InvHeader.class, InvTransaction.class, Item.class, Site.class, Warehouse.class,
                    WarehouseLocation.class, LotMaster.class).forEach(metadata::addAnnotatedClass);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                TypedQuery<InvTransactionDTO> query = session.createQuery(hql, InvTransactionDTO.class)
                        .setParameter("cid", 137L).setParameter("headerIds", Set.of(10L)).setParameter("stock", true);
                // Projection phục vụ kiểm HSD cả khi Header chưa INSERT, phải giữ nguyên ngày và policy đã lưu.
                assertThat(hql).contains("LEFT JOIN InvHeader", "trans.companyId = :cid",
                                "trans.manufacturedAt", "trans.expiredAt", "trans.data")
                        .doesNotContain("INNER JOIN InvHeader");
                assertThatCode(() -> query.setParameter("stock", null)).doesNotThrowAnyException();
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
