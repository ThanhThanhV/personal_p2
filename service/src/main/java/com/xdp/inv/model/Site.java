package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "site_idx_code", columnList = "companyId, code"),
        @Index(name = "site_idx_status", columnList = "companyId, status"),
        @Index(name = "site_idx_name", columnList = "companyId, name"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Site extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    String code;

    String name;

    String address;

    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    Map<String, Object> config;

    @Column(columnDefinition = "text")
    String description;

    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    Map<String, List<String>> involves;

    @Builder.Default
    String permission = ApplicationConstants.Permission.READ_ONLY.name();

    @Builder.Default
    Boolean lotRequired = Boolean.FALSE;

    @Builder.Default
    @Column(name = "is_location")
    Boolean isLocation = Boolean.FALSE;

    public static Site of(RequestContext context, SiteDTO dto) {
        return Site.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(dto.getCode())
                .name(dto.getName())
                .address(dto.getAddress())
                .config(dto.getConfig())
                .description(dto.getDescription())
                .involves(dto.getInvolves())
                .permission(dto.getPermission())
                .lotRequired(dto.getLotRequired())
                .isLocation(dto.getIsLocation())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public static Site syncFromMD(RequestContext context, SiteDTO dto) {
        return Site.builder()
                .id(Optional.ofNullable(dto.getId()).orElseGet(() -> SnowflakeId.getInstance().nextId()))
                .code(dto.getCode())
                .name(dto.getName())
                .address(dto.getAddress())
                .config(dto.getConfig())
                .description(dto.getDescription())
                .involves(dto.getInvolves())
                .permission(dto.getPermission())
                .lotRequired(dto.getLotRequired())
                .isLocation(dto.getIsLocation())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public void update(RequestContext context, SiteDTO dto) {
        this.setName(dto.getName());
        this.setAddress(dto.getAddress());
        this.setConfig(dto.getConfig());
        this.setInvolves(dto.getInvolves());
        this.setPermission(dto.getPermission());
        this.setLotRequired(dto.getLotRequired());
        this.setIsLocation(dto.getIsLocation());
        this.setDescription(dto.getDescription());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_INACTIVE));
    }

    public void updateSyncMD(RequestContext context, SiteDTO dto) {
        this.setAddress(Optional.ofNullable(dto.getAddress()).orElse(address));
        this.setConfig(Optional.ofNullable(dto.getConfig()).orElse(config));
        this.setInvolves(Optional.ofNullable(dto.getInvolves()).orElse(involves));
        this.setPermission(Optional.ofNullable(dto.getPermission()).orElse(permission));
        this.setLotRequired(Optional.ofNullable(dto.getLotRequired()).orElse(lotRequired));
        this.setIsLocation(Optional.ofNullable(dto.getIsLocation()).orElse(isLocation));
        this.setName(dto.getName());
        this.setDescription(dto.getDescription());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_INACTIVE));
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

    public SiteDTO toDTO() {
        return SiteDTO.builder()
                .id(id)
                .code(code)
                .name(name)
                .address(address)
                .config(config)
                .description(description)
                .involves(involves)
                .permission(permission)
                .lotRequired(lotRequired)
                .isLocation(isLocation)
                .companyId(getCompanyId())
                .createBy(getCreateBy())
                .updateBy(getUpdateBy())
                .createDate(getCreateDate())
                .modifiedDate(getModifiedDate())
                .status(getStatus())
                .build();
    }

    public String getWarehouseOrLocation() {
        if (Boolean.TRUE.equals(isLocation)) {
            return ApplicationConstants.SITE_CONFIG_LOCATION;
        }
        return ApplicationConstants.SITE_CONFIG_WAREHOUSE;
    }

}