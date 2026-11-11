package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistoryAction;
import jakarta.persistence.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "item_exchange_history", indexes = {
        @Index(name = "item_exchange_history_item_idx", columnList = "companyId,itemId,createDate"),
        @Index(name = "item_exchange_history_exchange_idx", columnList = "companyId,itemExchangeId,createDate")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemExchangeHistory", description = "Entity snapshot lịch sử cấu hình quy đổi; chỉ đọc qua API lịch sử")
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class ItemExchangeHistory extends PersistableEntity<Long> {

    @Id
    @Schema(description = "ID snapshot", example = "99001", accessMode = Schema.AccessMode.READ_ONLY)
    Long id;

    @Column(nullable = false)
    @Schema(description = "ID cấu hình quy đổi", example = "9001")
    Long itemExchangeId;

    @Column(nullable = false)
    @Schema(description = "ID hàng hóa", example = "101")
    Long itemId;

    @Column(nullable = false, precision = 38, scale = 12)
    @Schema(description = "Tỷ lệ tại thời điểm snapshot", example = "10")
    BigDecimal rate;

    @Column(nullable = false)
    @Schema(description = "Cờ chỉ cho phép số lượng nguyên tại thời điểm snapshot", example = "false")
    Boolean wholeQuantityOnly;

    @Column(nullable = false)
    @Schema(description = "Đơn vị nguồn", example = "BOX")
    String fromUnit;

    @Column(nullable = false)
    @Schema(description = "Đơn vị đích", example = "EA")
    String toUnit;

    @Column(nullable = false)
    @Schema(description = "Trạng thái khóa", example = "false")
    Boolean lock;

    // Luu chuoi de doc duoc lich su cu/khac phien ban; writer lay ma tu ApplicationConstants.
    @Column(nullable = false, length = 40)
    @Schema(description = "Nguồn phát sinh snapshot", example = "UI_API")
    String changeSource;

    @Builder.Default
    @Column(nullable = false, length = 20)
    @Schema(description = "Hành động lịch sử; DELETE chỉ dùng khi xóa vật lý cấu hình", example = "DELETE")
    String action = ItemExchangeHistoryAction.SNAPSHOT.name();

    public static ItemExchangeHistory snapshot(
            RequestContext context,
            ItemExchange exchange,
            ItemExchangeHistorySource source
    ) {
        return ItemExchangeHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemExchangeId(exchange.getId())
                .itemId(exchange.getItemId())
                .rate(exchange.getRate())
                .wholeQuantityOnly(exchange.getWholeQuantityOnly())
                .fromUnit(exchange.getFromUnit())
                .toUnit(exchange.getToUnit())
                .lock(Boolean.TRUE.equals(exchange.getLock()))
                .changeSource(source.name())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(exchange.getStatus())
                .isNew(true)
                .build();
    }

}
