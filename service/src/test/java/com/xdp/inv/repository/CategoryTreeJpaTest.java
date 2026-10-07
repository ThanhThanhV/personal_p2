package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.Category;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:category_tree;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class CategoryTreeJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = CategoryRepo.class),
            excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!CategoryRepo).*"))
    static class TestApplication {
    }

    @Autowired EntityManager entityManager;
    @Autowired CategoryRepo repo;

    @Test
    void returnsFullFlatListAndMatchesCodeOrNameWithAncestors() {
        category(1L, 137L, "goods-group", null, "ROOT", "Gốc", 0);
        category(2L, 137L, "goods-group", 1L, "CHILD", "Nhánh", 1);
        category(3L, 137L, "goods-group", 2L, "LEAF", "Lá cây", 1);
        category(4L, 137L, "goods-group", 1L, "SIBLING", "Bên cạnh", 1);
        category(5L, 137L, "goods-group", 1L, "LEAF-TWO", "Lá khác", 1);
        category(6L, 137L, "other-type", 1L, "OTHER", "Khác loại", 1);
        category(7L, 138L, "goods-group", 1L, "OTHER-TENANT", "Khác công ty", 1);
        entityManager.flush();
        entityManager.clear();

        List<Category> all = repo.findTreeRowsByType(137L, "goods-group", "#", -1);
        assertThat(all).extracting(Category::getCode)
                .containsExactly("CHILD", "LEAF", "LEAF-TWO", "ROOT", "SIBLING");
        assertThat(all).extracting(Category::getId).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(row -> {
            assertThat(row.getCompanyId()).isEqualTo(137L);
            assertThat(row.getType()).isEqualTo("goods-group");
        });
        assertThat(all.stream().filter(row -> row.getId().equals(3L)).findFirst().orElseThrow())
                .satisfies(row -> {
                    assertThat(row.getParentId()).isEqualTo(2L);
                    assertThat(row.getDescription()).isEqualTo("Mô tả LEAF");
                });

        assertThat(repo.findTreeRowsByType(137L, "goods-group", "leaf", -1))
                .extracting(Category::getCode).containsExactly("CHILD", "LEAF", "LEAF-TWO", "ROOT");
        assertThat(repo.findTreeRowsByType(137L, "goods-group", "lá cây", 1))
                .extracting(Category::getCode).containsExactly("CHILD", "LEAF", "ROOT");
        assertThat(repo.findTreeRowsByType(137L, "goods-group", "leaf", 0)).isEmpty();
        assertThat(repo.findTreeRowsByType(137L, "goods-group", "không có", -1)).isEmpty();
    }

    @Test
    void keepsOrphanFlatAndDoesNotCrossTypeForParent() {
        category(12L, 137L, "goods-group", 99L, "ORPHAN", "Mồ côi", 1);
        category(99L, 137L, "other-type", null, "OTHER-TYPE", "Khác loại", 1);
        entityManager.flush();
        entityManager.clear();

        assertThat(repo.findTreeRowsByType(137L, "goods-group", "orphan", -1))
                .extracting(Category::getCode).containsExactly("ORPHAN");
        assertThat(repo.findTreeRowsByType(137L, "goods-group", "#", -1))
                .extracting(Category::getCode).containsExactly("ORPHAN");
    }
    private void category(Long id, Long companyId, String type, Long parentId,
                          String code, String name, Integer status) {
        entityManager.persist(Category.builder().id(id).companyId(companyId).type(type)
                .parentId(parentId).code(code).name(name).status(status)
                .description("Mô tả " + code).build());
    }
}