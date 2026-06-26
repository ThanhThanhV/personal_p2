package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
        @Index(name = "warehouse_idx_site_code", columnList = "companyId, siteCode"),
        @Index(name = "warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Warehouse extends PersistableEntity<Long> {

    @Id
    Long id;

    @Deprecated
    Long siteId;

    String siteCode;

    String code;

    String name;

    String type;

    // import, export, import_export
    String policy;

    String capacityCode;

    String capacity;

    String maxLocationType;

    @Column(columnDefinition = "text")
    String description;

    public static Warehouse of(RequestContext context, WarehouseDTO dto) {
        return Warehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(dto.getCode())
                .name(dto.getName())
                .siteId(dto.getSiteId())
                .siteCode(dto.getSiteCode())
                .description(dto.getDescription())
                .type(dto.getType())
                .policy(dto.getPolicy())
                .capacityCode(dto.getCapacityCode())
                .capacity(dto.getCapacity())
                .maxLocationType(dto.getMaxLocationType())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public void update(RequestContext context, WarehouseDTO dto) {
        this.setName(dto.getName());
        this.setSiteId(dto.getSiteId());
        this.setSiteCode(dto.getSiteCode());
        this.setDescription(dto.getDescription());
        this.setType(dto.getType());
        this.setPolicy(dto.getPolicy());
        this.setCapacityCode(dto.getCapacityCode());
        this.setCapacity(dto.getCapacity());
        this.setMaxLocationType(dto.getMaxLocationType());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_INACTIVE));
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

}