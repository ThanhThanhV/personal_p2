package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh muc Kho
@Deprecated(forRemoval = true)
public class WarehouseDTO extends XDPBaseDTO implements CacheId<Long> {

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    @Schema(description = "ID cha")
    Long parentId;

    @Schema(description = "Phân loại kho")
    String type;

    @Schema(description = "Tên đối tượng")
    String name;

    @Override
    @CacheIndex(name = "code", priority = 10)
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    public String getCode() {
        return super.getCode();
    }

    // import,export,import_export
    @Schema(description = "Policy")
    String policy;

    @Schema(description = "Capacity mã")
    String capacityCode;

    @Schema(description = "Capacity")
    String capacity;

    @Schema(description = "Cấp tối đa của vị trí (ZONE, RACK, ROW, BIN, etc.)")
    String maxLocationType;

    // Dimension fields
    @Schema(description = "Length")
    Double length;
    @Schema(description = "Width")
    Double width;
    @Schema(description = "Height")
    Double height;
    @Schema(description = "Dimension unit")
    String dimensionUnit;

    // Capacity fields
    @Schema(description = "Max weight")
    Double maxWeight;
    @Schema(description = "Weight unit")
    String weightUnit;
    @Schema(description = "Max volume")
    Double maxVolume;
    @Schema(description = "Volume unit")
    String volumeUnit;
    @Schema(description = "Max items")
    Integer maxItems;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    public WarehouseDTO(Long id, String code, String name, String type, Long siteId, String siteCode,
                        String maxLocationType, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.maxLocationType = maxLocationType;
        this.status = status;
    }

    public WarehouseDTO(Long id, String code, String name, String type, Long siteId, String siteCode, String maxLocationType, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.maxLocationType = maxLocationType;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public WarehouseDTO(
            Long id,
            String code,
            String name,
            String type,
            Long siteId,
            String siteCode,
            String siteName,
            String maxLocationType,
            String description,
            Long companyId,
            Instant createDate,
            String createBy,
            Instant modifiedDate,
            String updateBy,
            Long version,
            Integer status) {

        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.siteName = siteName;
        this.maxLocationType = maxLocationType;
        this.description = description;

        setAuditFields(
                companyId,
                createDate,
                createBy,
                modifiedDate,
                updateBy,
                version,
                status
        );
    }

}
