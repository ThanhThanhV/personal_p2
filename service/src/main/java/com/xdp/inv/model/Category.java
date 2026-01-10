package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;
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
        @Index(name = "category_status_idx", columnList = "companyId, status"),
        @Index(name = "category_type_idx", columnList = "companyId, type"),
        @Index(name = "category_code_idx", columnList = "companyId, code"),
        @Index(name = "category_name_idx", columnList = "companyId, name"),
})
@IdClass(Identity.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public class Category extends PersistableEntity<Long> {
    @Id
    private Long id;
    //ItemType, ItemOrigin
    private String type;
    //ticket_person
    private String name;
    private String code;
    private Long parentId;

    private String itemType;

    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> locale;

    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> props;

    @Column(columnDefinition = "text")
    private String description;
    //tài khoản hoạch toán kế toán
    private String accountId;
    //tài khoản doanh thu
    private String revenueAccount;
    //Cost of goods sold account: tài khoản giá vốn
    private String cogsAccount;


    public static List<Category> of(RequestContext context, String type, List<CategoryRequest> requests) {
        return requests.stream().map(request -> Category.of(context, type, request)).toList();
    }

    public static Category of(RequestContext context, String type, CategoryRequest dto) {
        return Category.builder()
                .companyId(context.getCompanyId())
                .id(SnowflakeId.getInstance().nextId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .parentId(dto.getParentId())
                .revenueAccount(dto.getRevenueAccount())
                .locale(dto.getLocale())
                .accountId(dto.getAccountId())
                .cogsAccount(dto.getCogsAccount())
                .props(dto.getProps())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .name(dto.getName())
                .code(dto.getCode())
                .type(type)
                .itemType(dto.getItemType())
                .description(dto.getDescription())
                .build();
    }

    /**
     * Factory method để tạo Category từ CategoryDTO
     */
    public static Category of(RequestContext context, CategoryRequest dto) {
        return Category.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .revenueAccount(dto.getRevenueAccount())
                .locale(dto.getLocale())
                .accountId(dto.getAccountId())
                .cogsAccount(dto.getCogsAccount())
                .parentId(dto.getParentId())
                .props(dto.getProps())
                .locale(dto.getLocale())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .name(dto.getName())
                .code(dto.getCode())
                .type(dto.getType())
                .itemType(dto.getItemType())
                .description(dto.getDescription())
                .build();
    }

    /**
     * Factory method để tạo Category từ CategoryDTO
     */
    public static Category syncFromMD(RequestContext context, CategoryRequest dto) {
        return Category.builder()
                .id(dto.getId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .revenueAccount(dto.getRevenueAccount())
                .locale(dto.getLocale())
                .accountId(dto.getAccountId())
                .cogsAccount(dto.getCogsAccount())
                .parentId(dto.getParentId())
                .props(dto.getProps())
                .locale(dto.getLocale())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .name(dto.getName())
                .code(dto.getCode())
                .type(dto.getType())
                .itemType(dto.getItemType())
                .description(dto.getDescription())
                .build();
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

    public void update(RequestContext context, CategoryRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setLocale(request.getLocale());
        this.setUpdateBy(context.getRequester());
        this.setParentId(request.getParentId());
        this.setAccountId(request.getAccountId());
        this.setRevenueAccount(request.getRevenueAccount());
        this.setCogsAccount(request.getCogsAccount());
        this.setType(request.getType());
        this.setItemType(request.getItemType());
        this.setProps(request.getProps());
        this.setLocale(request.getLocale());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }

    public void updateSyncMD(RequestContext context, CategoryRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setLocale(request.getLocale());
        this.setUpdateBy(context.getRequester());
        this.setParentId(request.getParentId());
        this.setType(request.getType());
        this.setLocale(request.getLocale());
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

}
