/**
package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedCategoryAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.CategoryDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @deprecated Legacy cache client scheduled for phased removal. Use the corresponding
 * Inventory service for local reads or {@link SharedCategoryAPI} for remote calls.
 * /
@Slf4j
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-10", forRemoval = true)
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
        if ("codeAndType".equals(indexName)) {
            @SuppressWarnings("unchecked")
            Set<String> compositeKeys = (Set<String>) keys;
            return sharedCategoryAPI.getByCompositeKeys(context, compositeKeys);
        }
        return Collections.emptyList();
    }

    public Map<String, CategoryDTO> getMapByCodeAndType(RequestContext context, Set<String> codeAndTypeKeys) {
        return getMapByIndex(context, "codeAndType", codeAndTypeKeys);
    }

}
*/
