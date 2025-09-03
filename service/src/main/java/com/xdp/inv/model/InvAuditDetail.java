package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_audit_detail_idx", columnList = "companyId, auditId"),
        @Index(name = "inv_audit_item_idx", columnList = "companyId, itemId"),
        @Index(name = "inv_audit_lot_idx", columnList = "companyId, lotId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAuditDetail extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;

    private Long auditId;

    private Long itemId;

    private Long lotId;

    private String itemCode;

    private String lotCode;

    private Double auditQuantity;

    private Double available;

    private String reason;

    private String state;

    private String unit;

    private Double unitCost;

    /**
     * Tạo mới InvAuditDetail từ RequestContext và LotMaster
     */
    public static InvAuditDetail of(RequestContext context, Long auditId, com.xdp.inv.model.LotMaster lotMaster) {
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
                .unitCost(lotMaster.getUnitCost())
                .state("PENDING") // Trạng thái chờ kiểm kê
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    /**
     * Cập nhật số lượng kiểm kê
     */
    public void updateAuditQuantity(RequestContext context, AuditQuantityRequest request) {
        this.auditQuantity = request.getQuantity();
        this.reason = request.getReason();
        this.state = "COMPLETED";
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}
