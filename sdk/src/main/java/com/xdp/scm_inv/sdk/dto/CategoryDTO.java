package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Data
// Danh muc chung
@JsonIgnoreProperties(ignoreUnknown = true)
@Deprecated(forRemoval = true)
public class CategoryDTO extends XDPBaseDTO implements CacheId<Long> {

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Override
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    public String getCode() {
        return super.getCode();
    }

    @CacheIndex(name = "codeAndType", priority = 10)
    @Schema(hidden = true)
    public String getCodeAndTypeKey() {
        if (super.getCode() == null || this.type == null) {
            return null;
        }
        return super.getCode() + ":" + this.type;
    }

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "ID cấp cha")
    Long parentId;

    @Schema(description = "Vật tư/hàng hóa loại")
    String itemType;

    // Tai khoan ke toan
    @Schema(description = "ID tài khoản")
    String accountId;

    // Tai khoan doanh thu
    @Schema(description = "Revenue tài khoản")
    String revenueAccount;

    // Tai khoan gia von
    @Schema(description = "Cogs tài khoản")
    String cogsAccount;

    @Schema(description = "Locale")
    Map<String, Object> locale;

    @Schema(description = "Props")
    Map<String, Object> props;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Tiền tố sinh mã")
    String prefix;

    public CategoryDTO(Long id, String code, String type, String name, Long parentId, String itemType, String accountId,
                       String revenueAccount, String cogsAccount, Map<String, Object> locale, Map<String, Object> props, String description, String prefix,
                       Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                       String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.name = name;
        this.parentId = parentId;
        this.itemType = itemType;
        this.accountId = accountId;
        this.revenueAccount = revenueAccount;
        this.cogsAccount = cogsAccount;
        this.locale = locale;
        this.props = props;
        this.description = description;
        this.prefix = prefix;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
