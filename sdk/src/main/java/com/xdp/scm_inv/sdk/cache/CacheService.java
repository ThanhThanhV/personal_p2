package com.xdp.scm_inv.sdk.cache;

import com.xdp.lib.dto.RequestContext;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface CacheService<ID, DTO> {
    String getPrefix();

    Optional<DTO> getById(RequestContext context, ID id);

    List<DTO> getByIds(RequestContext context, Set<ID> ids);

    List<DTO> putCache(RequestContext context, List<DTO> items);

    void removeCache(RequestContext context, Set<ID> ids);
}
