package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedCategoryAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.CategoryDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryClient extends AnnotationCacheService<Long, CategoryDTO> {

    @Autowired
    private SharedCategoryAPI sharedCategoryAPI;

    @Override
    public String getPrefix() {
        return "scm:inventory:category";
    }

    @Override
    protected Class<CategoryDTO> getDtoClass() {
        return CategoryDTO.class;
    }

    @Override
    protected List<CategoryDTO> fetchByIds(RequestContext context, Set<Long> ids) {
        return sharedCategoryAPI.getByIds(context, ids);
    }

    @Override
    protected List<CategoryDTO> fetchByIndex(RequestContext context, String indexName, Set<?> keys) {
        // Cast to appropriate type based on index name
        @SuppressWarnings("unchecked")
        Set<String> stringKeys = (Set<String>) keys;
        return switch (indexName) {
            case "code" -> sharedCategoryAPI.findByCodes(context, stringKeys);
            default -> throw new IllegalArgumentException("Unknown index: " + indexName);
        };
    }

    public List<CategoryDTO> getByCode(RequestContext context, Set<String> codes) {
        return getByIndex(context, "code", codes);
    }

    public List<CategoryDTO> getByCode(RequestContext context, String... codes) {
        return getByIndex(context, "code", codes);
    }

    public Map<String, CategoryDTO> getMapByCodes(RequestContext context, Set<String> codes) {
        return getMapByIndex(context, "code", codes);
    }

}

