package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.service.CodeGeneratorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class ItemCodeGenerator extends AbstractCodeGenerator<ItemImportDataRequest> {

    private static final Logger log = LoggerFactory.getLogger(ItemCodeGenerator.class);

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
        if (items == null || items.isEmpty()) {
            return;
        }

        Map<Long, BaseCategory> categoryMap = (Map<Long, BaseCategory>) params.get("category");

        // Tạo list parameters cho từng item
        List<Map<String, Object>> itemParamsList = new ArrayList<>();
        for (ItemImportDataRequest item : items) {
            Map<String, Object> itemParams = createItemParams(item, categoryMap);
            itemParamsList.add(itemParams);
        }

        // Generate codes batch với dynamic parameters
        List<String> generatedCodes = codeGeneratorService.generateMultipleCodesWithDynamicParams(
                context, getCodeGenerator(), itemParamsList);

        // Assign codes to items
        for (int i = 0; i < items.size() && i < generatedCodes.size(); i++) {
            items.get(i).setCode(generatedCodes.get(i));
        }

        log.debug("Generated {} codes for items batch", generatedCodes.size());
    }

    /**
     * Tạo parameters cho một item cụ thể
     */
    private Map<String, Object> createItemParams(ItemImportDataRequest item, Map<Long, BaseCategory> categoryMap) {
        Map<String, Object> itemParams = new HashMap<>();

        // Thêm category information
        if (item.getGoodsTypeId() != null && categoryMap != null) {
            BaseCategory type = categoryMap.get(item.getGoodsTypeId());
            if (type != null) {
                itemParams.put("type", createCategoryFromBase(type));
            }
        }

        if (item.getGoodsGroupId() != null && categoryMap != null) {
            BaseCategory group = categoryMap.get(item.getGoodsGroupId());
            if (group != null) {
                itemParams.put("group", createCategoryFromBase(group));
            }
        }

        // Thêm các parameters khác nếu cần
        itemParams.put("name", item.getName());
        itemParams.put("description", item.getDescription());

        return itemParams;
    }

    /**
     * Convert BaseCategory to Category object for code generation
     */
    private com.xdp.inv.model.Category createCategoryFromBase(BaseCategory baseCategory) {
        com.xdp.inv.model.Category category = new com.xdp.inv.model.Category();
        category.setId(baseCategory.getId());
        category.setCode(baseCategory.getCode());
        category.setName(baseCategory.getName());
        return category;
    }

    public Long getSeq() {
        return currentSeq.incrementAndGet();
    }

    @Override
    public String getDefaultPattern() {
        return "{TYPE}-{GROUP}-{SEQ}";
    }


}
