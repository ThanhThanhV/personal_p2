package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.inv.dto.request.LotPickRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "lot_transaction_idx_item", columnList = "companyId, itemId"),
        @Index(name = "lot_transaction_idx_warehouse", columnList = "companyId, warehouseId"),
        @Index(name = "lot_transaction_idx_site_warehouse", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "lot_transaction_idx_inv_transaction", columnList = "companyId, invTransactionId"),
        @Index(name = "lot_transaction_idx_item_warehouse_status", columnList = "companyId, itemId, warehouseId, status"),
        @Index(name = "lot_transaction_idx_pick_status", columnList = "companyId, status"),
        @Index(name = "lot_transaction_idx_pick_expired", columnList = "companyId, expiredDate"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransaction extends PersistableEntity<Long> {

    @Id
    private Long id;

    private Long invHeaderId;

    private Long invTransactionId;

    private Long lotId;

    private Long itemId;

    private Long siteId;

    private Long warehouseId;

    private String refCode;

    private String refType;

    private String unit;

    private Double quantity;

    private Double unitCost;

    private String transCode;

    private Date expiredDate;

    private String reason;

    private String action;

    public static List<LotTransaction> createReserve(RequestContext context, LotPickRequest request) {
        List<LotTransaction> actions = new ArrayList<>();
        request.getPickItems().forEach(item -> {
            if (item.getQuantity() > 0) {
                actions.add(createReserve(context, request, item));
            }
        });
        return actions;
    }

    public static LotTransaction createReserve(RequestContext context, InvTransaction invTransaction, Item item, Long lotId, Double quantity, Double unitCost) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .invHeaderId(invTransaction.getInvHeaderId())
                .invTransactionId(invTransaction.getId())
                .lotId(lotId)
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .unit(item.getUnit())
                .quantity(quantity)
                .unitCost(unitCost)
                .build();
    }

    public static LotTransaction createReserve(RequestContext context, LotPickRequest request, LotPickItem item) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .invHeaderId(request.getInvHeaderId())
                .invTransactionId(request.getTransactionId())
                .itemId(request.getItemId())
                .siteId(request.getSiteId())
                .status(ApplicationConstants.STATUS_NEW)
                .warehouseId(request.getWarehouseId())
                .lotId(item.getLotId())
                .unit(item.getUnit())
                .quantity(item.getQuantity())
                .unitCost(item.getUnitCost())
                .expiredDate(request.getPickExpiredDate())
                .transCode(request.getTransCode())
                .build();
    }

    public static LotTransaction build(
            RequestContext context, InvHeader invHeader,
            InvTransaction invTransaction, LotMaster lotMaster, Double quantity
    ) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .invHeaderId(invHeader.getId())
                .invTransactionId(invTransaction.getId())
                .transCode(invHeader.getTransCode())
                .lotId(lotMaster.getId())
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .unit(lotMaster.getUnit())
                .quantity(quantity)
                .unitCost(lotMaster.getUnitCost())
                .status(ApplicationConstants.STATUS_NEW)
                .build();
    }

    public void updateFrom(RequestContext context, LotPickItem item) {
        setQuantity(item.getPick());
        setUnit(item.getUnit());
        setUnitCost(item.getUnitCost());
        setExpiredDate(item.getExpiredDate());
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

    /**
     * Cập nhật trạng thái PICK
     */
    public void updateStatus(Integer status, String reason) {
        setStatus(status);
        if (ApplicationConstants.STATUS_CANCELLED.equals(status)) {
            this.reason = reason;
        }
    }

    /**
     * Phê duyệt PICK - trừ thực tế
     */
    public void approve() {
        this.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

}
