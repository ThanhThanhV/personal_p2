package com.xdp.scm_inv.sdk.utils;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Getter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class IdCollector {

    final Set<Long> recordIds = ConcurrentHashMap.newKeySet();

    final Set<Long> locationIds = ConcurrentHashMap.newKeySet();

    final Set<Long> itemIds = ConcurrentHashMap.newKeySet();

    final Set<Long> warehouseIds = ConcurrentHashMap.newKeySet();

    final Set<Long> siteIds = ConcurrentHashMap.newKeySet();

    final Set<String> refCodes = ConcurrentHashMap.newKeySet();

    final Set<String> transCodes = ConcurrentHashMap.newKeySet();

    final List<Date> transDates = new CopyOnWriteArrayList<>();

    public void addRecordId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) recordIds.add(id);
    }

    public void addRecordIds(Set<Long> ids) {
        if (ObjectUtils.isNotEmpty(ids)) recordIds.addAll(ids);
    }

    public void addLocationId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) locationIds.add(id);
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

    public void addRefCode(String refCode) {
        if (ObjectUtils.isNotEmpty(refCode)) refCodes.add(refCode);
    }

    public void addTransCode(String transCode) {
        if (ObjectUtils.isNotEmpty(transCode)) transCodes.add(transCode);
    }

    public void addTransDate(Date transDate) {
        if (ObjectUtils.isNotEmpty(transDate)) transDates.add(transDate);
    }

}
