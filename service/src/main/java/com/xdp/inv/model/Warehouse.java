package com.xdp.inv.model;

import com.xdp.inv.integration.CatalogCoexistenceListener;
import jakarta.persistence.EntityListeners;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.WarehouseDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Optional;
import java.util.Objects;

@EntityListeners(CatalogCoexistenceListener.class)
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
        @Index(name = "warehouse_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class Warehouse extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long siteId;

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

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static Warehouse of(RequestContext context, WarehouseDTO dto, Long siteId) {
        return Warehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(dto.getCode())
                .name(dto.getName())
                .siteId(siteId)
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
                .isNew(true)
                .build();
    }

    public static Warehouse syncFromMD(RequestContext context, WarehouseDTO dto, Long siteId) {
        return Warehouse.builder()
                .id(Optional.ofNullable(dto.getId()).orElseGet(() -> SnowflakeId.getInstance().nextId()))
                .code(dto.getCode())
                .name(dto.getName())
                .siteId(siteId)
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
                .status(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_ACTIVE))
                .isNew(true)
                .build();
    }

    public boolean updateSyncMD(RequestContext context, WarehouseDTO dto, Long resolvedSiteId) {
        String nextName = Optional.ofNullable(dto.getName()).orElse(name);
        Long nextSiteId = Optional.ofNullable(resolvedSiteId).orElse(siteId);
        String nextDescription = Optional.ofNullable(dto.getDescription()).orElse(description);
        String nextType = Optional.ofNullable(dto.getType()).orElse(type);
        String nextPolicy = Optional.ofNullable(dto.getPolicy()).orElse(policy);
        String nextCapacityCode = Optional.ofNullable(dto.getCapacityCode()).orElse(capacityCode);
        String nextCapacity = Optional.ofNullable(dto.getCapacity()).orElse(capacity);
        String nextMaxLocationType = Optional.ofNullable(dto.getMaxLocationType()).orElse(maxLocationType);
        Integer nextStatus = Optional.ofNullable(dto.getStatus()).orElse(getStatus());

        if (Objects.equals(name, nextName)
                && Objects.equals(siteId, nextSiteId)
                && Objects.equals(description, nextDescription)
                && Objects.equals(type, nextType)
                && Objects.equals(policy, nextPolicy)
                && Objects.equals(capacityCode, nextCapacityCode)
                && Objects.equals(capacity, nextCapacity)
                && Objects.equals(maxLocationType, nextMaxLocationType)
                && Objects.equals(getStatus(), nextStatus)) {
            return false;
        }

        this.setName(nextName);
        this.setSiteId(nextSiteId);
        this.setDescription(nextDescription);
        this.setType(nextType);
        this.setPolicy(nextPolicy);
        this.setCapacityCode(nextCapacityCode);
        this.setCapacity(nextCapacity);
        this.setMaxLocationType(nextMaxLocationType);
        this.setStatus(nextStatus);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        return true;
    }

    public void update(RequestContext context, WarehouseDTO dto, Long siteId) {
        this.setName(dto.getName());
        this.setSiteId(siteId);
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
