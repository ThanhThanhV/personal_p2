package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Objects;
import java.util.Optional;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "warehouse_location_idx_code", columnList = "companyId, code"),
        @Index(name = "warehouse_location_idx_name", columnList = "companyId, name"),
        @Index(name = "warehouse_location_idx_type", columnList = "companyId, type"),
        @Index(name = "warehouse_location_idx_warehouse_code", columnList = "companyId, warehouseCode"),
        @Index(name = "warehouse_location_idx_parent_code", columnList = "companyId, parentCode"),
        @Index(name = "warehouse_location_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseLocation extends PersistableEntity<Long> {

    @Id
    Long id;

    String warehouseCode;

    String parentCode;

    String code;

    String name;

    String type;

    String pathCode;

    String pathName;

    // import, export, import_export
    String policy;

    String capacityCode;

    String capacity;

    Integer level;

    Boolean isLeaf;

    @Column(columnDefinition = "text")
    String description;

    public static WarehouseLocation of(RequestContext context, WarehouseLocationDTO dto) {
        WarehouseLocation location = WarehouseLocation.builder()
                .id(SnowflakeId.getInstance().nextId())
                .warehouseCode(dto.getWarehouseCode())
                .parentCode(dto.getParentCode())
                .code(dto.getCode())
                .name(dto.getName())
                .type(dto.getType())
                .pathCode(dto.getPathCode())
                .pathName(dto.getPathName())
                .policy(dto.getPolicy())
                .capacityCode(dto.getCapacityCode())
                .capacity(dto.getCapacity())
                .description(dto.getDescription())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
        location.initializeHierarchy(dto.getParentCode());
        return location;
    }

    public void update(RequestContext context, WarehouseLocationDTO dto) {
        this.setWarehouseCode(dto.getWarehouseCode());
        this.setName(dto.getName());
        this.setDescription(dto.getDescription());
        this.setType(dto.getType());
        this.setPolicy(dto.getPolicy());
        this.setCapacityCode(dto.getCapacityCode());
        this.setCapacity(dto.getCapacity());
        this.setPathCode(dto.getPathCode());
        this.setPathName(dto.getPathName());

        if (!Objects.equals(this.parentCode, dto.getParentCode())) {
            this.initializeHierarchy(dto.getParentCode());
        }

        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_INACTIVE));
    }

    void initializeHierarchy(String parentCode) {
        this.parentCode = parentCode;
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

}
