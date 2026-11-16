package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.utils.MessageContext;
import org.springframework.http.ResponseEntity;

import java.util.Locale;
import java.util.Map;

final class InventoryMigrationResponses {

    private InventoryMigrationResponses() {
    }

    static ResponseEntity<BaseResponse<Map<String, Object>>> invalidWorkspace(
            InventoryWorkspaceValidationException exception) {
        BaseResponse<Map<String, Object>> response = new BaseResponse.builder<Map<String, Object>>()
                .code(InventoryWorkspaceValidationException.CODE)
                .title(MessageContext.getMessage("inventory_migrate_validation_failed_title", Locale.forLanguageTag("vi")))
                .message(exception.getMessage()).data(exception.getReport()).build();
        return ResponseEntity.badRequest().body(response);
    }
}
