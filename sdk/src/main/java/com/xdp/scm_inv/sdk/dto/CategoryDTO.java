package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Data
// Danh muc chung
@JsonIgnoreProperties(ignoreUnknown = true)
public class CategoryDTO extends XDPBaseDTO implements CacheId<Long> {

    @CacheIndex(name = "code", priority = 10)
    String code;

    String type;

    String name;

    Long parentId;

    String itemType;

    // Tai khoan ke toan
    String accountId;

    // Tai khoan doanh thu
    String revenueAccount;

    // Tai khoan gia von
    String cogsAccount;

    Map<String, Object> locale;

    Map<String, Object> props;

    String description;

    public CategoryDTO(Long id, String code, String type, String name, Long parentId, String itemType, String accountId,
                       String revenueAccount, String cogsAccount, Map<String, Object> locale, Map<String, Object> props, String description,
                       Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                       String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.name = name;
        this.parentId = parentId;
        this.itemType = itemType;
        this.accountId = accountId;
        this.revenueAccount = revenueAccount;
        this.cogsAccount = cogsAccount;
        this.locale = locale;
        this.props = props;
        this.description = description;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}