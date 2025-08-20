package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.utils.ApplicationConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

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
    public String generateSingleCode(RequestContext requestContext, Map<String, Object> params) {
        // Tạo dynamic params cho sequence riêng (chỉ các key quan trọng)
        // Tạo code params cho pattern replacement (tất cả params)
        Map<String, String> codeParams = createCodeParams(params);

        // Sử dụng CodeGeneratorService với logic policy đã được refactor
        return codeGeneratorService.generateCodeWithDynamicKey(
                requestContext,
                getCodeGenerator(),
                params,
                codeParams
        );
    }
    /**
     * Tạo code params cho pattern replacement
     * Bao gồm tất cả parameters được convert thành string
     */
    private Map<String, String> createCodeParams(Map<String, Object> params) {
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

        return codeParams;
    }

    @Override
    public void generateCode(RequestContext context, List<ItemImportDataRequest> items, Map<String, Object> params) {
        Map<Long, BaseCategory> categoryMap = (Map<Long, BaseCategory>) params.get("category");
        items.forEach(item->{

        });
    }

    public Long getSeq() {
        return currentSeq.incrementAndGet();
    }

    @Override
    public String getDefaultPattern() {
        return "{TYPE}-{GROUP}-{SEQ}";
    }


}
