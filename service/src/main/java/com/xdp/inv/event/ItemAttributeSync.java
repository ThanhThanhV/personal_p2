package com.xdp.inv.event;

import com.xdp.inv.dto.AttributeDTO;
import com.xdp.inv.service.ItemAttributeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.DataType;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Nhận thuộc tính hàng hóa từ md-service (entity = "scm_item_attribute").
 */
@Component
@Slf4j
@Deprecated(forRemoval = true)
public class ItemAttributeSync implements MDSync {

    @Autowired
    ItemAttributeService itemAttributeService;

    @Override
    public String getEntity() {
        return "scm_item_attribute";
    }

    @Override
    public void process(JsonObject payload) {
        JsonObject data = payload.getJsonObject("data");
        if (data == null || data.isEmpty()) {
            return;
        }
        Long companyId = data.getLong("companyId");
        Long itemId = data.getLong("itemId");
        String itemCode = data.getString("itemCode");
        if (companyId == null || (itemId == null && itemCode == null)) {
            log.warn("Bỏ qua sync thuộc tính từ MD: thiếu định danh, data={}", data);
            return;
        }
        RequestContext context = RequestContext.of(companyId, "system");
        itemAttributeService.replaceAllFromMd(context, itemId, itemCode, readAttributes(data));
    }

    static List<AttributeDTO> readAttributes(JsonObject data) {
        JsonArray raw = data.getJsonArray("attributes");
        if (raw == null) {
            return List.of();
        }
        List<AttributeDTO> result = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            JsonObject element = raw.getJsonObject(i);
            result.add((AttributeDTO) AttributeDTO.builder()
                    .code(element.getString("code"))
                    .name(element.getString("name"))
                    .dataType(parseDataType(element.getString("dataType")))
                    .values(element.getJsonArray("values") == null
                            ? List.of() : element.getJsonArray("values").getList())
                    .status(element.getInteger("status"))
                    .build());
        }
        return result;
    }

    private static DataType parseDataType(String raw) {
        if (raw == null) {
            return DataType.STRING;
        }
        try {
            return DataType.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return DataType.STRING;
        }
    }
}