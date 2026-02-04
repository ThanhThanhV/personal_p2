package com.xdp.scm_inv.sdk.utils;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Getter
@FieldDefaults(level = AccessLevel.PROTECTED)
public class IdCollector {

    final Set<Long> recordIds = ConcurrentHashMap.newKeySet();

    final Set<Long> locationIds = ConcurrentHashMap.newKeySet();

    final Set<Long> itemIds = ConcurrentHashMap.newKeySet();

    final Set<Long> warehouseIds = ConcurrentHashMap.newKeySet();

    final Set<Long> siteIds = ConcurrentHashMap.newKeySet();

    final Set<Long> refIds = ConcurrentHashMap.newKeySet();

    final Set<String> refCodes = ConcurrentHashMap.newKeySet();

    final Set<String> transCodes = ConcurrentHashMap.newKeySet();

    final List<Date> dates = new CopyOnWriteArrayList<>();

    final Set<Long> orgIds = ConcurrentHashMap.newKeySet();

    final Set<String> supplierCodes = ConcurrentHashMap.newKeySet();

    final Set<String> taxCodes = ConcurrentHashMap.newKeySet();

    final Set<String> termCodes = ConcurrentHashMap.newKeySet();

    final Set<String> accountCodes = ConcurrentHashMap.newKeySet();

    final Set<String> userIds = ConcurrentHashMap.newKeySet();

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

    public void addRefId(Long refId) {
        if (ObjectUtils.isNotEmpty(refId)) refIds.add(refId);
    }

    public void addRefCode(String refCode) {
        if (ObjectUtils.isNotEmpty(refCode)) refCodes.add(refCode);
    }

    public void addTransCode(String transCode) {
        if (ObjectUtils.isNotEmpty(transCode)) transCodes.add(transCode);
    }

    public void addDate(Date date) {
        if (ObjectUtils.isNotEmpty(date)) dates.add(date);
    }

    public void addOrgId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) orgIds.add(id);
    }

    public void addSupplierCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) supplierCodes.add(code);
    }

    public void addTaxCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) taxCodes.add(code);
    }

    public void addTermCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) termCodes.add(code);
    }

    public void addAccountCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) accountCodes.add(code);
    }

    public void addUserId(String id) {
        if (ObjectUtils.isNotEmpty(id) && !Objects.equals(id, "system")) userIds.add(id);
    }

}
