package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.WarehouseRequest;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "warehouse_code_idx", columnList = "companyId, code"),
        @Index(name = "warehouse_site_idx", columnList = "companyId, siteId"),
        @Index(name = "warehouse_status_idx", columnList = "companyId, status"),
        @Index(name = "warehouse_type_idx", columnList = "companyId, type"),
        @Index(name = "warehouse_parent_idx", columnList = "companyId, parentId"),
        @Index(name = "warehouse_name_idx", columnList = "companyId, name"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class Warehouse extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long parentId;
    private Long siteId;
    private String code;
    //warehouse/zone/rack
    private String type;
    private String name;
    //import,export,import_export
    private String policy;
    private String capacityCode;
    private String capacity;

    // Hierarchy fields
    private Integer level;
    private Boolean isLeaf;

    @Column(columnDefinition = "text")
    private String description;

    public static Warehouse of(RequestContext context, WarehouseRequest dto) {
        Warehouse warehouse = Warehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .code(dto.getCode())
                .name(dto.getName())
                .siteId(dto.getSiteId())
                .description(dto.getDescription())
                .type(dto.getType())
                .parentId(dto.getParentId())
                .build();
                
        // Set hierarchy fields
        warehouse.initializeHierarchy(dto.getParentId());
        return warehouse;
    }

    public void updateFrom(RequestContext context, WarehouseRequest request) {
        this.setName(request.getName());
        this.setSiteId(request.getSiteId());
        this.setDescription(request.getDescription());
        this.setType(request.getType());
        
        // Update parent relationship if changed
        if (!java.util.Objects.equals(this.parentId, request.getParentId())) {
            this.initializeHierarchy(request.getParentId());
        }
        
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }
    
    private void initializeHierarchy(Long parentId) {
        this.parentId = parentId;
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}