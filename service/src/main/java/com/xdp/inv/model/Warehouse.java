package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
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
        @Index(name = "warehouse_idx_code", columnList = "companyId, code"),
        @Index(name = "warehouse_idx_name", columnList = "companyId, name"),
        @Index(name = "warehouse_idx_type", columnList = "companyId, type"),
        @Index(name = "warehouse_idx_site", columnList = "companyId, siteId"),
        @Index(name = "warehouse_idx_parent", columnList = "companyId, parentId"),
        @Index(name = "warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Warehouse extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    Long parentId;

    Long siteId;

    String code;

    // Loai: warehouse/zone/rack
    String type;

    String name;

    String pathCode;

    String pathName;

    //import,export,import_export
    String policy;

    String capacityCode;

    String capacity;

    // Hierarchy fields
    Integer level;

    Boolean isLeaf;

    @Column(columnDefinition = "text")
    String description;

    public static Warehouse of(RequestContext context, WarehouseDTO dto) {
        Warehouse warehouse = Warehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(dto.getCode())
                .name(dto.getName())
                .pathCode(dto.getPathCode())
                .pathName(dto.getPathName())
                .siteId(dto.getSiteId())
                .description(dto.getDescription())
                .type(dto.getType())
                .parentId(dto.getParentId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();

        // Set hierarchy fields
        warehouse.initializeHierarchy(dto.getParentId());
        return warehouse;
    }

    public void update(RequestContext context, WarehouseDTO dto) {
        this.setName(dto.getName());
        this.setSiteId(dto.getSiteId());
        this.setDescription(dto.getDescription());
        this.setType(dto.getType());
        this.setPathCode(dto.getPathCode());
        this.setPathName(dto.getPathName());

        // Update parent relationship if changed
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