package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * Lịch sử cấu hình giá tiêu chuẩn trên Item.
 *
 * <p>Bảng này chỉ phục vụ truy vết thay đổi cấu hình. Giá dùng để định giá giao dịch
 * vẫn phải đọc từ snapshot trên inv_transaction/lot_transaction.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_standard_cost_history",
        indexes = {
                @Index(
                        name = "item_standard_cost_history_item_idx",
                        columnList = "companyId, itemId, createDate"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class ItemStandardCostHistory extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long itemId;

    @Column(precision = 38, scale = 6)
    BigDecimal oldStandardCost;

    @Column(precision = 38, scale = 6)
    BigDecimal newStandardCost;

    String pricingMethod;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    Source source;

    public static ItemStandardCostHistory of(
            RequestContext context,
            Item item,
            BigDecimal oldStandardCost,
            Source source
    ) {
        return ItemStandardCostHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemId(item.getId())
                .oldStandardCost(oldStandardCost)
                .newStandardCost(item.getStandardCost())
                .pricingMethod(item.getPricingMethod())
                .source(source)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .isNew(true)
                .build();
    }

    public enum Source {
        API_CREATE,
        API_UPDATE,
        MD_SYNC_CREATE,
        MD_SYNC_UPDATE,
        IMPORT_CREATE,
        IMPORT_UPDATE,
        COST_IMPORT_UPDATE,
        MIGRATION_BASELINE
    }
}
