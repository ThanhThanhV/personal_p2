package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LotCatalogSearchPostgresContractTest {

    @Test
    void nullableKeywordIsControlledByFlagAndNeverPassedToStringFunction() throws Exception {
        Method method = LotCatalogRepo.class.getMethod(
                "search", Long.class, boolean.class, String.class,
                boolean.class, List.class, Pageable.class);
        String query = method.getAnnotation(Query.class).value()
                .replaceAll("\\s+", " ")
                .toUpperCase();

        assertThat(query)
                .contains(":FILTERKEYWORD = FALSE")
                .contains("UPPER(C.CODE) LIKE CONCAT('%', :KEYWORD, '%')")
                .doesNotContain("UPPER(:KEYWORD)")
                .doesNotContain("LOWER(:KEYWORD)")
                .doesNotContain(":KEYWORD IS NULL");
    }
}
