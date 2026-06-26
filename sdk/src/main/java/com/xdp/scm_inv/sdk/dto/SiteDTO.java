package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SiteDTO extends XDPBaseDTO implements CacheId<Long> {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @CacheIndex(name = "code", priority = 10)
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Address")
    String address;

    @Schema(description = "Cấu hình")
    Map<String, Object> config;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Involves")
    private Map<String, List<String>> involves;

    @Schema(description = "Permission")
    private String permission;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = ApplicationConstants.ENTITY_ACTIVE;

    public SiteDTO(Long id, String code, String name, String address,
                   Map<String, Object> config, String description, String permission,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status
    ) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.address = address;
        this.config = config;
        this.description = description;
        this.permission = permission;

        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    @Deprecated
    public String getConfigWarehouse() {
        return Optional.ofNullable(config.get("warehouseConfig"))
                .map(m -> (Map<?, ?>) m)
                .map(m -> m.get("maxType"))
                .map(Object::toString)
                .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
    }

}