package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.inv.dto.request.SiteRequest;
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
        @Index(name = "site_code_idx", columnList = "companyId, code"),
        @Index(name = "site_status_idx", columnList = "companyId, status"),
        @Index(name = "site_name_idx", columnList = "companyId, name"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class Site extends PersistableEntity<Long> {
    @Id
    private Long id;
    private String code;
    private String name;
    private String address;

    @Column(columnDefinition = "text")
    private String description;

    public static Site of(RequestContext context, SiteRequest dto) {
        return Site.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .code(dto.getCode())
                .name(dto.getName())
                .address(dto.getAddress())
                .description(dto.getDescription())
                .build();
    }

    public void updateFrom(RequestContext context, SiteRequest request) {
        this.setName(request.getName());
        this.setAddress(request.getAddress());
        this.setDescription(request.getDescription());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}