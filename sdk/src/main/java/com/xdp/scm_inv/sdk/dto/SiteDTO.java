package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.md.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SiteDTO extends XDPBaseDTO implements CacheId<Long> {

    Long id;

    @CacheIndex(name = "code", priority = 10)
    String code;

    String name;

    String address;

    Map<String, Object> config;

    String description;

    @Builder.Default
    Integer status = ApplicationConstants.ENTITY_ACTIVE;

    private Map<String, List<String>> involves;

    public SiteDTO(Long id, String code, String name, String address, Map<String, Object> config, String description,
                   Long companyId, Date createDate, String createBy, Date modifiedDate,
                   String updateBy, Long version, Integer status
    ) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.address = address;
        this.config = config;
        this.description = description;

        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}