package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.inv.dto.request.CategoryRequest;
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
        @Index(name = "category_parent_idx", columnList = "companyId, parentId"),
        @Index(name = "category_idx", columnList = "companyId,type, code"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class Category extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    //ItemType, ItemOrigin
    private String type;
    //ticket_person
    private String name;
    private String code;
    private Long parentId;
    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> locale;
    //person, material, function...
    private String description;

    /**
     * Factory method để tạo Category từ CategoryDTO
     */
    public static Category of(RequestContext context, CategoryRequest dto) {
        return Category.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .parentId(dto.getParentId())
                .locale(dto.getLocale())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .name(dto.getName())
                .code(dto.getCode())
                .type(dto.getType())
                .description(dto.getDescription())
                .build();
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

    /**
     * Cập nhật thông tin từ CategoryDTO
     */
    public void updateFrom(RequestContext context, CategoryRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setLocale(request.getLocale());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }

    /**
     * Kiểm tra xem category có hợp lệ không
     */
    public boolean isValid() {
        return getStatus() != null && getStatus() == Constants.ENTITY_ACTIVE
                && code != null && !code.trim().isEmpty()
                && type != null && !type.trim().isEmpty();
    }

    /**
     * Tạo bản sao của category
     */
    public Category copy(RequestContext context) {
        return Category.builder()
                .companyId(this.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .name(this.name + " (Copy)")
                .code(this.code + "_copy")
                .type(this.type)
                .description(this.description)
                .build();
    }


}
