package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_audit_detail_idx_audit_id", columnList = "companyId, auditId"),
        @Index(name = "inv_audit_detail_idx_item_code", columnList = "companyId, itemCode"),
        @Index(name = "inv_audit_detail_idx_lot_code", columnList = "companyId, lotCode"),
        @Index(name = "inv_audit_detail_idx_state", columnList = "companyId, state")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditDetail extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    Long auditId;

    Long itemId;

    Long lotId;

    String itemCode;

    String lotCode;

    Double auditQuantity;

    Double available;

    Double discrepancy;

    String reason;

    //INIT, PENDING, Audited ,Missing,Canceled
    String state;

    String unit;

    Double unitCost;

    BigDecimal totalAmount;

    /**
     * Tạo mới InvAuditDetail từ RequestContext và LotMaster
     */
    public static InvAuditDetail of(RequestContext context, Long auditId, LotMaster lotMaster) {
        return InvAuditDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .auditId(auditId)
                .itemId(lotMaster.getItemId())
                .lotId(lotMaster.getId())
                .itemCode(lotMaster.getItemCode())
                .lotCode(lotMaster.getCode())
                .auditQuantity(0.0) // Số lượng kiểm kê ban đầu = 0
                .available(lotMaster.getAvailable()) // Số lượng có sẵn từ lot
                .unit(lotMaster.getUnit())
                .totalAmount(lotMaster.getTotalAmount())
                .unitCost(lotMaster.getUnitCost())
                .state(ApplicationConstants.AuditState.INIT.name()) // Trạng thái chờ kiểm kê
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_DRAFT)
                .build();
    }

    /**
     * Cập nhật số lượng kiểm kê
     */
    public void updateAuditQuantity(RequestContext context, AuditQuantityRequest request) {
        this.auditQuantity = request.getQuantity();
        this.reason = request.getReason();
        this.discrepancy = getAuditQuantity() - getAvailable();
        if (discrepancy < 0) {
            setState(ApplicationConstants.AuditState.MISSING.name());
        } else if (discrepancy > 0) {
            setState(ApplicationConstants.AuditState.EXCESS.name());
        } else {
            setState(ApplicationConstants.AuditState.MATCH.name());
        }
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}
