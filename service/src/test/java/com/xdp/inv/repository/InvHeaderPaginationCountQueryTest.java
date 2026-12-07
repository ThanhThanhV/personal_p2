package com.xdp.inv.repository;

import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.DeclaredQuery;
import org.springframework.data.jpa.repository.query.QueryEnhancer;

import static org.assertj.core.api.Assertions.assertThat;

class InvHeaderPaginationCountQueryTest {

    @ParameterizedTest
    @ValueSource(strings = {"searchWithTask", "searchAll"})
    void explicitCountPreservesEveryFilterWithoutDerivingFromCancelableSubquery(String methodName) {
        Method method = Arrays.stream(InvHeaderRepo.class.getMethods())
                .filter(candidate -> candidate.getName().equals(methodName)
                        && Page.class.isAssignableFrom(candidate.getReturnType()))
                .findFirst().orElseThrow();
        Query query = method.getAnnotation(Query.class);
        assertThat(query.countQuery()).as("Explicit count for pageable " + methodName).isNotBlank();

        String mainFrom = "FROM {h-schema}inv_header ih";
        String expectedFilters = query.value().substring(query.value().indexOf(mainFrom));
        expectedFilters = expectedFilters.substring(0, expectedFilters.lastIndexOf("ORDER BY"));
        assertThat(normalize(query.countQuery())).isEqualTo(normalize("SELECT COUNT(*) " + expectedFilters));

        // Chạy đúng bộ sinh SQL của Spring với count đã khai báo; không đưa CASE của projection vào count.
        String enhancedCount = QueryEnhancer.create(DeclaredQuery.nativeQuery(query.countQuery()))
                .createCountQueryFor(null);
        assertThat(enhancedCount).doesNotContain("AS cancelable", "THEN TRUE", "ih.data");
    }

    private String normalize(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }
}
