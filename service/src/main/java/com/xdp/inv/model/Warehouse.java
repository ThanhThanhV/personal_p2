package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.WarehouseRequest;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.Map;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "warehouse_code_idx", columnList = "companyId, code"),
        @Index(name = "warehouse_site_idx", columnList = "companyId, siteId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class Warehouse extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private Long parentId;
    private Long siteId;
    private String code;
    //warehouse,rack,shelf,bin
    private String type;
    private String name;
    private String capacityCode;
    
    // Hierarchy fields
    private Integer level;
    @Column(columnDefinition = "text")
    private String path;
    private Boolean isLeaf;
    
    // Dimension fields
    private Double length;
    private Double width; 
    private Double height;
    private String dimensionUnit; // cm, m, etc.
    
    // Capacity fields
    private Double maxWeight;
    private String weightUnit; // kg, ton
    private Double maxVolume;
    private String volumeUnit; // m3, l
    private Integer maxItems;
    
    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "text")
    private Map<String, Object> location;
    
    @Column(columnDefinition = "text")
    private String description;

    public static Warehouse of(RequestContext context, WarehouseRequest dto) {
        Warehouse warehouse = Warehouse.builder()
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
                .length(dto.getLength())
                .width(dto.getWidth())
                .height(dto.getHeight())
                .dimensionUnit(dto.getDimensionUnit())
                .maxWeight(dto.getMaxWeight())
                .weightUnit(dto.getWeightUnit())
                .maxVolume(dto.getMaxVolume())
                .volumeUnit(dto.getVolumeUnit())
                .maxItems(dto.getMaxItems())
                .location(dto.getLocation())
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
        
        // Update dimensions
        this.setLength(request.getLength());
        this.setWidth(request.getWidth());
        this.setHeight(request.getHeight());
        this.setDimensionUnit(request.getDimensionUnit());
        
        // Update capacity
        this.setMaxWeight(request.getMaxWeight());
        this.setWeightUnit(request.getWeightUnit());
        this.setMaxVolume(request.getMaxVolume());
        this.setVolumeUnit(request.getVolumeUnit());
        this.setMaxItems(request.getMaxItems());
        
        // Update location
        this.setLocation(request.getLocation());
        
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
        if (parentId == null) {
            this.level = 1;
            this.path = this.id.toString();
            this.isLeaf = true;
        } else {
            // Note: Parent's information should be fetched from database
            // This is just a placeholder - actual implementation in service layer
            this.level = null; // Will be set in service layer
            this.path = null;  // Will be set in service layer
            this.isLeaf = true;
        }
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}