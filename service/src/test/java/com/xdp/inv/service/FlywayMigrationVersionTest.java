package com.xdp.inv.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FlywayMigrationVersionTest {

    @Test
    void runtimeMigrationVersionsAreUnique() throws Exception {
        Resource[] migrations = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:db/migration/V*.sql");
        assertThat(migrations).isNotEmpty();
        Map<String, List<String>> scriptsByVersion = new LinkedHashMap<>();
        for (Resource migration : migrations) {
            String filename = migration.getFilename();
            assertThat(filename).isNotNull().contains("__");
            String version = filename.substring(1, filename.indexOf("__"));
            List<BigInteger> parts = new ArrayList<>();
            for (String part : version.split("[._]")) {
                parts.add(new BigInteger(part));
            }
            while (parts.size() > 1 && parts.getLast().signum() == 0) {
                parts.removeLast();
            }
            scriptsByVersion.computeIfAbsent(parts.toString(), ignored -> new ArrayList<>()).add(filename);
        }
        Map<String, List<String>> duplicates = new LinkedHashMap<>();
        scriptsByVersion.forEach((version, scripts) -> {
            if (scripts.size() > 1) {
                duplicates.put(version, scripts);
            }
        });
        assertThat(duplicates).as("Flyway từ chối nhiều migration cùng version: %s", duplicates).isEmpty();
    }
}
