package com.xdp.inv.model;

import com.xdp.inv.integration.CatalogCoexistenceListener;
import jakarta.persistence.EntityListeners;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;

@EntityListeners(CatalogCoexistenceListener.class)
@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_exchange_idx", columnList = "companyId, itemId"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemExchange", description = "Entity cấu hình một cạnh quy đổi đơn vị có hướng của Item")
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class ItemExchange extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    @Schema(description = "ID cấu hình", example = "9001", accessMode = Schema.AccessMode.READ_ONLY)
    Long id;

    @Column(nullable = false)
    @Schema(description = "ID hàng hóa", example = "101")
    Long itemId;

    @Schema(description = "ID company/tenant", example = "1", accessMode = Schema.AccessMode.READ_ONLY)
    Long companyId;

    @Column(nullable = false, precision = 38, scale = 12)
    @Schema(description = "Số lượng đơn vị đích trên 1 đơn vị nguồn", example = "10")
    BigDecimal rate;

    @Column(nullable = false)
    @Schema(description = "Đơn vị nguồn đã chuẩn hóa", example = "BOX")
    String fromUnit;

    @Column(nullable = false)
    @Schema(description = "Đơn vị đích đã chuẩn hóa", example = "EA")
    String toUnit;

    @Builder.Default
    @Column(nullable = false)
    @Schema(description = "Chỉ cho phép nhập số lượng nguyên theo đơn vị nguồn", example = "false")
    Boolean wholeQuantityOnly = false;

    @Builder.Default
    @Schema(description = "Rule bị khóa; base identity luôn được khóa", example = "false")
    Boolean lock = false;

    public static List<ItemExchange> of(RequestContext context, Item item, List<ItemExchangeRequest> requests) {
        return requests.stream().map(exchange -> of(context, item, exchange)).toList();
    }

    public static ItemExchange of(RequestContext context, Item item, ItemExchangeRequest request) {
        return ItemExchange.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .itemId(item.getId())
                .rate(request.getRate())
                .wholeQuantityOnly(request.getWholeQuantityOnly())
                .fromUnit(CodeValidator.validateAndNormalizeUnit(request.getFromUnit()))
                .toUnit(CodeValidator.validateAndNormalizeUnit(request.getToUnit()))
                .lock(request.getLock() != null ? request.getLock() : false)
                .build();
    }

    public void updateFrom(RequestContext context, ItemExchangeRequest request) {
        this.setFromUnit(CodeValidator.validateAndNormalizeUnit(request.getFromUnit()));
        this.setToUnit(CodeValidator.validateAndNormalizeUnit(request.getToUnit()));
        this.setRate(request.getRate());
        this.setWholeQuantityOnly(request.getWholeQuantityOnly());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

    public ItemExchangeDTO toItemExchangeDTO() {
        return ItemExchangeDTO.builder()
                .id(id)
                .companyId(companyId)
                .itemId(itemId)
                .rate(rate)
                .wholeQuantityOnly(wholeQuantityOnly)
                .fromUnit(fromUnit)
                .toUnit(toUnit)
                .lock(lock)
                .createDate(getCreateDate())
                .createBy(getCreateBy())
                .modifiedDate(getModifiedDate())
                .updateBy(getUpdateBy())
                .version(getVersion())
                .status(getStatus())
                .build();
    }

}
