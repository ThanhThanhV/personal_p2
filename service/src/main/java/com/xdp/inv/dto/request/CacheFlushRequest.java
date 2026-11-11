package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AccessLevel;
import lombok.Data;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;
import java.util.Set;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class CacheFlushRequest implements Serializable {

    Set<String> types; // array of cache types to flush (e.g. ["item", "warehouse", "site", "category"])

    Set<Long> itemIds;
    Set<String> itemCodes;

    Set<Long> warehouseIds;
    Set<String> warehouseCodes;

    Set<Long> siteIds;
    Set<String> siteCodes;

    Set<Long> categoryIds;

}
