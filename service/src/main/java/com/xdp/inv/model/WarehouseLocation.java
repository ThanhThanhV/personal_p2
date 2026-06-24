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
        @Index(name = "warehouse_location_idx_parent", columnList = "companyId, parentId"),
        @Index(name = "warehouse_location_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseLocation extends PersistableEntity<Long> {

    @Id
    Long id;

    @Deprecated
    Long warehouseId;

    String warehouseCode;

    Long parentId;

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
                .warehouseId(dto.getWarehouseId())
                .warehouseCode(dto.getWarehouseCode())
                .parentId(dto.getParentId())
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
        location.initializeHierarchy(dto.getParentId());
        return location;
    }

    public void update(RequestContext context, WarehouseLocationDTO dto) {
        this.setWarehouseId(dto.getWarehouseId());
        this.setWarehouseCode(dto.getWarehouseCode());
        this.setName(dto.getName());
        this.setDescription(dto.getDescription());
        this.setType(dto.getType());
        this.setPolicy(dto.getPolicy());
        this.setCapacityCode(dto.getCapacityCode());
        this.setCapacity(dto.getCapacity());
        this.setPathCode(dto.getPathCode());
        this.setPathName(dto.getPathName());

        if (!java.util.Objects.equals(this.parentId, dto.getParentId())) {
            this.initializeHierarchy(dto.getParentId());
        }

        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_INACTIVE));
    }

    void initializeHierarchy(Long parentId) {
        this.parentId = parentId;
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

}
