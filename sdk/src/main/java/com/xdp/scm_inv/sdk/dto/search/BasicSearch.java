package com.xdp.scm_inv.sdk.dto.search;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
public class BasicSearch {

    // ===== Default constants =====
    static final String DEFAULT_STRING = "#";
    static final Long DEFAULT_LONG = -1L;
    static final Integer DEFAULT_INT = -1;
    static final Set<String> DEFAULT_STRING_SET = Set.of(DEFAULT_STRING);
    static final Set<Long> DEFAULT_LONG_SET = Set.of(DEFAULT_LONG);

    // Tìm kiếm theo mã giao dịch, mã hóa đơn , số chứng từ
    @Builder.Default
    String keyword = DEFAULT_STRING;

    @Builder.Default
    Integer status = DEFAULT_INT;

    @Builder.Default
    Long siteId = DEFAULT_LONG;

    @Builder.Default
    Long id = DEFAULT_LONG;

    @Builder.Default
    String transaction = DEFAULT_STRING;

    @Builder.Default
    String unit = DEFAULT_STRING;

    @Builder.Default
    Set<String> units = DEFAULT_STRING_SET;

    @Builder.Default
    Set<Long> ids = DEFAULT_LONG_SET;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )
    Instant fromDate;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )
    Instant toDate;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )
    Instant startDate;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )
    Instant endDate;

    @Builder.Default
    Set<String> itemTypes = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> ignoreItemTypes = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> types = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> refCodes = DEFAULT_STRING_SET;

    boolean isPermission;

    public Set<Long> getIds() {
        if (ids == null) {
            return Set.of(-1L);
        }
        return ids;
    }

    public Set<String> getItemTypes() {
        if (itemTypes == null) {
            return DEFAULT_STRING_SET;
        }
        return itemTypes;
    }

    public String getKeyword() {
        if (keyword != null && !keyword.isEmpty()) {
            return keyword.toLowerCase();
        } else {
            return "#";
        }
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

    public void setKeyword(String keyword) {
        this.keyword = ObjectUtils.isEmpty(keyword) ? DEFAULT_STRING : keyword;
    }

    public void setSiteId(Long siteId) {
        this.siteId = ObjectUtils.isEmpty(siteId) ? DEFAULT_INT : siteId;
    }

    public void setId(Long id) {
        this.id = ObjectUtils.isEmpty(id) ? DEFAULT_INT : id;
    }

    public void setTransaction(String transaction) {
        this.transaction = ObjectUtils.isEmpty(transaction) ? DEFAULT_STRING : transaction;
    }

    public void setUnit(String unit) {
        this.unit = ObjectUtils.isEmpty(unit) ? DEFAULT_STRING : unit;
    }

    public void setUnits(Set<String> units) {
        this.units = ObjectUtils.isEmpty(units) ? DEFAULT_STRING_SET : units;
    }

    public void setStatus(Integer status) {
        this.status = ObjectUtils.isEmpty(status) ? DEFAULT_INT : status;
    }

    public void setTypes(Set<String> types) {
        this.types = ObjectUtils.isEmpty(types) ? DEFAULT_STRING_SET : types;
    }

    public void setRefCodes(Set<String> refCodes) {
        this.refCodes = ObjectUtils.isEmpty(refCodes) ? DEFAULT_STRING_SET : refCodes;
    }

    public void setItemTypes(Set<String> itemTypes) {
        this.itemTypes = ObjectUtils.isEmpty(itemTypes) ? DEFAULT_STRING_SET : itemTypes;
    }

    public void setIgnoreItemTypes(Set<String> ignoreItemTypes) {
        this.ignoreItemTypes = ObjectUtils.isEmpty(ignoreItemTypes) ? DEFAULT_STRING_SET : ignoreItemTypes;
    }

}
