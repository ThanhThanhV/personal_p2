package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.service.CodeGeneratorService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class ItemCodeGenerator extends AbstractCodeGenerator<ItemImportDataRequest> {

    @Autowired
    protected CodeGeneratorService codeGeneratorService;

    @Override
    public String getPattern() {
        return getCodeGenerator().getPattern();
    }

    @Override
    public String getEntity() {
        return Item.class.getSimpleName();
    }

    @Override
    public String generateCode(RequestContext requestContext, Map<String, Object> params) {
        // Tạo dynamic params cho sequence riêng (chỉ dùng type, group, origin)
        Map<String, Object> dynamicParams = new HashMap<>();
        if (params != null) {
            // Extract category info for sequence key
            Category type = (Category) params.get("type");
            Category group = (Category) params.get("group");
            if (type != null) dynamicParams.put("type", type.getCode());
            if (group != null) dynamicParams.put("group", group.getCode());
        }

        // Tạo code params cho pattern replacement
        Map<String, String> codeParams = new HashMap<>();
        if (params != null) {
            params.forEach((key, value) -> {
                if (value instanceof Category) {
                    codeParams.put(key.toUpperCase(), ((Category) value).getCode());
                } else if (value != null) {
                    codeParams.put(key.toUpperCase(), value.toString());
                }
            });
        }

        // Sử dụng CodeGeneratorService với dynamic key để có sequence riêng cho mỗi combination
        return codeGeneratorService.generateCodeWithDynamicKey(
            requestContext, 
            getEntity(), 
            getDefaultPattern(), 
            dynamicParams, 
            codeParams
        );
    }

    @Override
    public void generateCode(RequestContext context, List<ItemImportDataRequest> items, Map<String, Object> params) {
        Map<Long,Category> categoryMap= (Map<Long, Category>) params.get("category");

    }

    protected String parseCodePattern(Long sequence, Map<String, Object> params) {
        LocalDateTime now = LocalDateTime.now();
        String code = getPattern().toUpperCase()
                .replace("{YYYY}", String.format("%04d", now.getYear()))
                .replace("{YY}", String.format("%02d", now.getYear() % 100))
                .replace("{MM}", String.format("%02d", now.getMonthValue()))
                .replace("{DD}", String.format("%02d", now.getDayOfMonth()));
        int count = String.valueOf(getCodeGenerator().getMaxSeq()).length();
        String formatString = String.format("%%0%dd", count);
        String seqStr = String.format(formatString, sequence);
        code = code.replace("{SEQ}", seqStr);
        if (params != null) {
            for (Map.Entry<String, Object> entry : params.entrySet()) {
                if (entry.getValue() != null) {
                    code = code.replace("{" + entry.getKey().toUpperCase() + "}", entry.getValue().toString());
                }
            }
        }
        return code;
    }

    public Long getSeq() {
        return currentSeq.incrementAndGet();
    }

    @Override
    public String getDefaultPattern() {
        return "{TYPE}-{GROUP}-{YYYY}{MM}{DD}-{SEQ}";
    }

}
