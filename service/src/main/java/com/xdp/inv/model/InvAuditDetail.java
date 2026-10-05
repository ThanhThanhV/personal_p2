package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.mobile.dto.request.AuditQuantityMobileRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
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
        @Index(name = "inv_audit_detail_idx_adjustment_picker", columnList = "companyId, id"),
        @Index(name = "inv_audit_detail_idx_audit_lot", columnList = "companyId, auditId, lotId"),
        @Index(name = "inv_audit_detail_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "inv_audit_detail_idx_lot_id", columnList = "companyId, lotId"),
        @Index(name = "inv_audit_detail_idx_state", columnList = "companyId, state")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditDetail extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    Long auditId;

    @Column(nullable = false)
    Long itemId;

    Long lotId;

    @Column(precision = 38, scale = 6)
    BigDecimal auditQuantity;

    @Column(precision = 38, scale = 6)
    BigDecimal available;

    @Column(precision = 38, scale = 6)
    BigDecimal discrepancy;

    String reason;

    //INIT, PENDING, Audited ,Missing,Canceled
    String state;

    String unit;

    @Column(precision = 38, scale = 6)
    BigDecimal unitCost;

    @Column(precision = 38, scale = 6)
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
                .auditQuantity(BigDecimal.ZERO) // Số lượng kiểm kê ban đầu = 0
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

        BigDecimal available = getAvailable() != null
                ? getAvailable()
                : BigDecimal.ZERO;

        this.discrepancy = this.auditQuantity.subtract(available);

        int compare = this.discrepancy.compareTo(BigDecimal.ZERO);
        if (compare < 0) {
            setState(ApplicationConstants.AuditState.MISSING.name());
        } else if (compare > 0) {
            setState(ApplicationConstants.AuditState.EXCESS.name());
        } else {
            setState(ApplicationConstants.AuditState.MATCH.name());
        }

        setModifiedDate(context.getRequestTime());
        setUpdateBy(context.getRequester());
    }

    public void updateAuditQuantityMobile(RequestContext context, AuditQuantityMobileRequest request) {
        this.auditQuantity = request.getQuantity();
        this.reason = request.getReason();

        BigDecimal available = getAvailable() != null
                ? getAvailable()
                : BigDecimal.ZERO;

        this.discrepancy = this.auditQuantity.subtract(available);

        int compare = this.discrepancy.compareTo(BigDecimal.ZERO);
        if (compare < 0) {
            setState(ApplicationConstants.AuditState.MISSING.name());
        } else if (compare > 0) {
            setState(ApplicationConstants.AuditState.EXCESS.name());
        } else {
            setState(ApplicationConstants.AuditState.MATCH.name());
        }

        setModifiedDate(context.getRequestTime());
        setUpdateBy(context.getRequester());
    }

}
