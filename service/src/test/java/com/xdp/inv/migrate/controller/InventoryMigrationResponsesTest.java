package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.lib.dto.BaseResponse;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryMigrationResponsesTest {

    @Test
    void returnsFriendlyVietnameseErrorAndKeepsSearchableDetailsInResponseData() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
        try {
            Map<String, Object> report = Map.of("readyToMerge", false, "totalErrors", 2L,
                    "issues", List.of(Map.of("rule", "UNIT_CONVERSION", "header_code", "GR-1", "item_code", "ITEM")));
            ResponseEntity<BaseResponse<Map<String, Object>>> response = InventoryMigrationResponses
                    .invalidWorkspace(new InventoryWorkspaceValidationException(report));
            assertThat(response.getStatusCode().value()).isEqualTo(400);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().getCode()).isEqualTo(InventoryWorkspaceValidationException.CODE);
            assertThat(response.getBody().getData()).isEqualTo(report);
            assertThat(response.getBody().getMessage()).contains("2", "chi tiết").doesNotContain("SELECT", "{0}");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }
}
