package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.dto.PoGrInvUsageDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Setter
@Getter
@Entity
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "po_receiving_balance",
        indexes = {
                @Index(name = "po_receiving_balance_unique_po_tx", columnList = "companyId, poHeaderCode, poTransactionId", unique = true),
                @Index(name = "po_receiving_balance_idx_item_warehouse", columnList = "companyId, siteId, warehouseId, itemId")
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PoReceivingBalance extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    // PO
    @Column(nullable = false)
    String poHeaderCode;

    @Column(nullable = false)
    Long poTransactionId;

    // Item warehouse key
    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    // Don vi da duoc quy doi: item.unit
    @Column(nullable = false, length = 50)
    String unit;

    // PO sau quy sau khi quy doi item.unit
    @Column(nullable = false, precision = 38, scale = 6)
    BigDecimal poQuantity;

    // GR da duoc quy doi
    @Column(nullable = false, precision = 38, scale = 6)
    BigDecimal grQuantity;

    // INV-GR da quy doi
    @Column(nullable = false, precision = 38, scale = 6)
    BigDecimal invQuantity;

    // So PO con treo o kho theo cong thuc hien tai
    // Vi sao khong dung grQuantity de tinh, vi invQuantity co the dung =< grQuantity, neu dung grQuantity se bi lech so
    // balanceQuantity = poQuantity - invQuantity
    @Column(nullable = false, precision = 38, scale = 6)
    BigDecimal quantity;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant lastSyncDate;

    // Chi luu PO goc chua quy doi
    // {
    //   "poOriginalQuantity": 100,
    //   "poOriginalUnit": "BOX"
    // }
    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> data;

    public static PoReceivingBalance create(
            RequestContext context,
            PoGrInvUsageDTO dto,
            ItemDTO itemDTO,
            Long siteId,
            Long warehouseId,
            BigDecimal poQuantity,
            BigDecimal grQuantity,
            BigDecimal invQuantity,
            BigDecimal quantity
    ) {
        return PoReceivingBalance.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .poHeaderCode(dto.getPoHeaderCode())
                .poTransactionId(dto.getPoTransactionId())
                .itemId(itemDTO.getId())
                .siteId(siteId)
                .warehouseId(warehouseId)
                .unit(itemDTO.getUnit())
                .poQuantity(poQuantity)
                .grQuantity(grQuantity)
                .invQuantity(invQuantity)
                .quantity(quantity)
                .data(buildData(dto))
                .lastSyncDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    public void update(
            RequestContext context,
            PoGrInvUsageDTO dto,
            ItemDTO itemDTO,
            Long siteId,
            Long warehouseId,
            BigDecimal poQuantity,
            BigDecimal grQuantity,
            BigDecimal invQuantity,
            BigDecimal quantity
    ) {
        this.setPoHeaderCode(dto.getPoHeaderCode());
        this.setItemId(itemDTO.getId());
        this.setSiteId(siteId);
        this.setWarehouseId(warehouseId);
        this.setUnit(itemDTO.getUnit());
        this.setPoQuantity(poQuantity);
        this.setGrQuantity(grQuantity);
        this.setInvQuantity(invQuantity);
        this.setQuantity(quantity);
        this.setData(buildData(dto));
        this.setLastSyncDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    private static Map<String, Object> buildData(PoGrInvUsageDTO dto) {
        Map<String, Object> data = new HashMap<>();
        data.put("poOriginalQuantity", dto.getPoQuantity());
        data.put("poOriginalUnit", dto.getPoUnit());
        return data;
    }

}
