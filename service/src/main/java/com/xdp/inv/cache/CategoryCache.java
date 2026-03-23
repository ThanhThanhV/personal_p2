/*
package com.xdp.inv.cache;

import com.xdp.inv.dto.response.BaseCategory;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.cache.BaseCacheService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class CategoryCache extends BaseCacheService<Long, BaseCategory> {

    @Autowired
    private CategoryRepo categoryRepo;

    @Override
    public String getPrefix() {
        return "scm:inventory:category";
    }

    @Override
    protected List<BaseCategory> fetchByIds(RequestContext requestContext, Set<Long> ids) {
        return categoryRepo.findByIds(requestContext.getCompanyId(), ids).collect(Collectors.toList());
    }
}
*/
