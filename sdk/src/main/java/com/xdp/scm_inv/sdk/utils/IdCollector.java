package com.xdp.scm_inv.sdk.utils;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.*;

@Getter
@FieldDefaults(level = AccessLevel.PROTECTED)
public class IdCollector {

    final Set<Long> recordIds = new HashSet<>();

    final Set<String> locationCodes = new HashSet<>();

    final Set<Long> locationIds = new HashSet<>();

    final Set<String> itemCodes = new HashSet<>();

    final Set<Long> itemIds = new HashSet<>();

    final Set<String> warehouseCodes = new HashSet<>();

    final Set<Long> warehouseIds = new HashSet<>();

    final Set<String> siteCodes = new HashSet<>();

    final Set<Long> siteIds = new HashSet<>();

    final Set<String> lotCodes = new HashSet<>();

    final Set<Long> refIds = new HashSet<>();

    final Set<String> refCodes = new HashSet<>();

    final Set<String> transCodes = new HashSet<>();

    final List<Instant> dates = new ArrayList<>();

    final Set<Long> orgIds = new HashSet<>();

    final Set<String> supplierCodes = new HashSet<>();

    final Set<String> taxCodes = new HashSet<>();

    final Set<String> termCodes = new HashSet<>();

    final Set<String> accountCodes = new HashSet<>();

    final Set<String> userIds = new HashSet<>();

    public void addRecordId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) recordIds.add(id);
    }

    public void addRecordIds(Set<Long> ids) {
        if (ObjectUtils.isNotEmpty(ids)) recordIds.addAll(ids);
    }

    public void addLocationCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) locationCodes.add(code);
    }

    public void addLocationId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) locationIds.add(id);
    }

    public void addItemCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) itemCodes.add(code);
    }

    public void addItemId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) itemIds.add(id);
    }

    public void addWarehouseCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) warehouseCodes.add(code);
    }

    public void addWarehouseId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) warehouseIds.add(id);
    }

    public void addSiteCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) siteCodes.add(code);
    }

    public void addSiteId(Long id) {
        if (ObjectUtils.isNotEmpty(id)) siteIds.add(id);
    }

    public void addLotCode(String code) {
        if (ObjectUtils.isNotEmpty(code)) lotCodes.add(code);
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

    public void addDate(Instant date) {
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
