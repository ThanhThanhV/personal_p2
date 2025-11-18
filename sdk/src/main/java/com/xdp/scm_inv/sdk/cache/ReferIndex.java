package com.xdp.scm_inv.sdk.cache;

import com.xdp.lib.dto.RequestContext;
import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

@Data
@Builder
public class ReferIndex<ID, DTO, KEY> {
    private final String indexName;
    private final Function<DTO, KEY> keyExtractor;
    private final fetchByIndex<ID, DTO, KEY> fetcher;

    public ReferIndex(String indexName,Function<DTO, KEY> keyExtractor,fetchByIndex<ID, DTO, KEY> fetcher) {
        this.indexName = indexName;
        this.keyExtractor = keyExtractor;
        this.fetcher = fetcher;
    }

    public KEY extractKey(DTO dto) {
        return keyExtractor.apply(dto);
    }

    public List<DTO> fetch(RequestContext context, Set<KEY> keys) {
        return fetcher.fetch(context, keys);
    }

    @FunctionalInterface
    public interface fetchByIndex<ID, DTO, KEY> {
        List<DTO> fetch(RequestContext context, Set<KEY> keys);
    }
}