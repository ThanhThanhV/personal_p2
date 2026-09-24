package com.xdp.inv.repository;

import com.xdp.inv.model.Category;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Đối chiếu goods-group công ty 137 trên PostgreSQL dev bằng giao dịch chỉ đọc. */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "CATEGORY_TREE_DB_TEST", matches = "true")
class CategoryTreePostgresDevSmokeTest {

    private static final long COMPANY_ID = 137L;
    private static final String TYPE = "goods-group";

    @Autowired EntityManager entityManager;
    @Autowired CategoryRepo repo;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {
        @Bean
        CategoryRepo categoryRepo(EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(CategoryRepo.class);
        }
    }

    @Test
    void readsFullGoodsGroupAndFindsChildWithAncestors() {
        entityManager.createNativeQuery("SET TRANSACTION READ ONLY").executeUpdate();
        long count = ((Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM scm_inv_service.category
                WHERE company_id = :cid AND type = :type
                """).setParameter("cid", COMPANY_ID).setParameter("type", TYPE)
                .getSingleResult()).longValue();
        assertThat(count).as("Công ty 137 có danh mục goods-group").isPositive();

        List<Category> all = repo.findTreeRowsByType(COMPANY_ID, TYPE, "#", -1);
        assertThat(all).hasSize((int) count);
        assertThat(all).extracting(Category::getId).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(row -> {
            assertThat(row.getCompanyId()).isEqualTo(COMPANY_ID);
            assertThat(row.getType()).isEqualTo(TYPE);
        });

        @SuppressWarnings("unchecked")
        List<Object[]> children = entityManager.createNativeQuery("""
                SELECT c.id, c.code, c.name, c.parent_id
                FROM scm_inv_service.category c
                JOIN scm_inv_service.category p ON p.id = c.parent_id
                  AND p.company_id = c.company_id AND p.type = c.type
                WHERE c.company_id = :cid AND c.type = :type AND c.code IS NOT NULL
                ORDER BY c.id LIMIT 1
                """).setParameter("cid", COMPANY_ID).setParameter("type", TYPE).getResultList();
        assertThat(children).as("goods-group công ty 137 có quan hệ cha con").isNotEmpty();
        Object[] child = children.getFirst();
        long childId = ((Number) child[0]).longValue();
        long parentId = ((Number) child[3]).longValue();
        List<Category> found = repo.findTreeRowsByType(COMPANY_ID, TYPE, (String) child[1], -1);
        assertThat(found).extracting(Category::getId).contains(childId, parentId);
        assertThat(found).extracting(Category::getId).doesNotHaveDuplicates();
        assertThat(found.stream().filter(row -> row.getId().equals(childId)).findFirst().orElseThrow()
                .getParentId()).isEqualTo(parentId);
    }
}