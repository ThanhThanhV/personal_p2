package com.xdp.inv.model;

import com.xdp.inv.integration.CatalogCoexistenceListener;
import jakarta.persistence.EntityListeners;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@EntityListeners(CatalogCoexistenceListener.class)
@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "category_idx", columnList = "companyId, type, code", unique = true),
        @Index(name = "category_idx_parent", columnList = "companyId, parentId"),
        @Index(name = "category_idx_type", columnList = "companyId, type"),
        @Index(name = "category_idx_code", columnList = "companyId, code"),
        @Index(name = "category_idx_name", columnList = "companyId, name"),
        @Index(name = "category_idx_status", columnList = "companyId, status"),
})
@IdClass(Identity.class)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class Category extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    // attribute,...
    String type;

    String name;

    String code;

    Long parentId;

    String itemType;

    // Tai khoan hach toan tu ke toan
    String accountId;

    // Tai khoan doanh thu
    String revenueAccount;

    // Tai khoan gia von
    String cogsAccount;

    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    Map<String, Object> locale;

    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    Map<String, Object> props;

    @Column(columnDefinition = "TEXT")
    String description;

    String prefix;

    @Transient
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    List<Attribute> attributes;

    public CategoryDetailsDTO toCategoryDTO() {
        return CategoryDetailsDTO.builder()
                .id(getId())
                .type(getType())
                .name(getName())
                .code(getCode())
                .parentId(getParentId())
                .info(CategoryInfoDTO.builder().categoryId(getId()).companyId(getCompanyId())
                        .itemType(getItemType()).accountId(getAccountId()).revenueAccount(getRevenueAccount())
                        .cogsAccount(getCogsAccount()).prefix(getPrefix()).build())
                .locale(getLocale())
                .props(getProps())
                .description(getDescription())
                .companyId(getCompanyId())
                .version(getVersion())
                .createDate(getCreateDate())
                .createBy(getCreateBy())
                .modifiedDate(getModifiedDate())
                .updateBy(getUpdateBy())
                .status(getStatus())
                .build();
    }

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
                .prefix(dto.getPrefix())
                .build();
    }

    /**
     * Factory method để tạo Category từ CategoryDetailsDTO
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
                .prefix(dto.getPrefix())
                .build();
    }

    /**
     * Factory method để tạo Category từ CategoryDetailsDTO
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
                .status(Optional.ofNullable(dto.getStatus()).orElse(Constants.ENTITY_ACTIVE))
                .name(dto.getName())
                .code(dto.getCode())
                .type(dto.getType())
                .itemType(dto.getItemType())
                .description(dto.getDescription())
                .prefix(dto.getPrefix())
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
        this.setPrefix(request.getPrefix());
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

    public boolean updateSyncMD(
            RequestContext context,
            CategoryRequest request,
            Set<String> providedFields
    ) {
        String nextName = providedFields.contains("name") ? request.getName() : name;
        String nextCode = providedFields.contains("code") ? request.getCode() : code;
        String nextDescription = providedFields.contains("description") ? request.getDescription() : description;
        String nextPrefix = providedFields.contains("prefix") ? request.getPrefix() : prefix;
        Map<String, Object> nextLocale = providedFields.contains("locale") ? request.getLocale() : locale;
        Long nextParentId = providedFields.contains("parentId") ? request.getParentId() : parentId;
        String nextType = providedFields.contains("type") ? request.getType() : type;
        String nextItemType = providedFields.contains("itemType") ? request.getItemType() : itemType;
        String nextAccountId = providedFields.contains("accountId") ? request.getAccountId() : accountId;
        String nextRevenueAccount = providedFields.contains("revenueAccount")
                ? request.getRevenueAccount() : revenueAccount;
        String nextCogsAccount = providedFields.contains("cogsAccount")
                ? request.getCogsAccount() : cogsAccount;
        Map<String, Object> nextProps = providedFields.contains("props") ? request.getProps() : props;
        Integer nextStatus = providedFields.contains("status") ? request.getStatus() : getStatus();

        if (Objects.equals(name, nextName)
                && Objects.equals(code, nextCode)
                && Objects.equals(description, nextDescription)
                && Objects.equals(prefix, nextPrefix)
                && Objects.equals(locale, nextLocale)
                && Objects.equals(parentId, nextParentId)
                && Objects.equals(type, nextType)
                && Objects.equals(itemType, nextItemType)
                && Objects.equals(accountId, nextAccountId)
                && Objects.equals(revenueAccount, nextRevenueAccount)
                && Objects.equals(cogsAccount, nextCogsAccount)
                && Objects.equals(props, nextProps)
                && Objects.equals(getStatus(), nextStatus)) {
            return false;
        }

        this.setName(nextName);
        this.setCode(nextCode);
        this.setDescription(nextDescription);
        this.setPrefix(nextPrefix);
        this.setLocale(nextLocale);
        this.setParentId(nextParentId);
        this.setType(nextType);
        this.setItemType(nextItemType);
        this.setAccountId(nextAccountId);
        this.setRevenueAccount(nextRevenueAccount);
        this.setCogsAccount(nextCogsAccount);
        this.setProps(nextProps);
        this.setStatus(nextStatus);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        return true;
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
