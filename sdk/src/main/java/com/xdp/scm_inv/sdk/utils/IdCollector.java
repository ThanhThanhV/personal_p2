package com.xdp.scm_inv.sdk.utils;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.HashSet;
import java.util.Set;

@Getter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class IdCollector {

    final Set<Long> recordIds = new HashSet<>();
    final Set<Long> itemIds = new HashSet<>();
    final Set<Long> warehouseIds = new HashSet<>();
    final Set<Long> siteIds = new HashSet<>();

    public void addRecordId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) recordIds.add(id);
    }

    public void addRecordIds(Set<Long> ids) {
        if (ObjectUtils.isNotEmpty(ids)) recordIds.addAll(ids);
    }

    public void addItemId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) itemIds.add(id);
    }

    public void addWarehouseId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) warehouseIds.add(id);
    }

    public void addSiteId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) siteIds.add(id);
    }

}
