package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_audit_detail_idx", columnList = "companyId, auditId"),
        @Index(name = "inv_audit_detail_item_code_idx", columnList = "companyId, itemCode"),
        @Index(name = "inv_audit_detail_lot_code_idx", columnList = "companyId, lotCode"),
        @Index(name = "inv_audit_detail_state_idx", columnList = "companyId,state")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAuditDetail extends PersistableEntity<Long> {
    @Id
    private Long id;

    private Long auditId;

    private Long itemId;

    private Long lotId;

    private String itemCode;

    private String lotCode;

    private Double auditQuantity;

    private Double available;
    private Double discrepancy;

    private String reason;

    //INIT, PENDING, Audited ,Missing,Canceled
    private String state;

    private String unit;

    private Double unitCost;

    private BigDecimal totalAmount;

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
