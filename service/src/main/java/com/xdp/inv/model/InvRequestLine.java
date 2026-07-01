package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.InvRequestLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import java.time.Instant;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "inv_request_line", indexes = {
        @Index(name = "idx_inv_req_line_code", columnList = "companyId, requestCode"),
        @Index(name = "idx_inv_req_line_item", columnList = "companyId, itemCode")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvRequestLine extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "request_code", nullable = false, length = 50)
    String requestCode;

    @Column(nullable = false, length = 50)
    String itemCode;

    @Column(nullable = false)
    BigDecimal reqQuantity;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    @Column(length = 100)
    String warehouseCode;

    @Column(length = 100)
    String locationCode;

    @Column(length = 100)
    String lotCode;

    public static InvRequestLine of(RequestContext context, String requestCode, InvTransactionDTO tx) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return InvRequestLine.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestCode(requestCode)
                .itemCode(tx.getItemCode())
                .reqQuantity(tx.getQuantity())
                .executedQuantity(BigDecimal.ZERO)
                .unit(tx.getUnit())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }

    public static InvRequestLine of(RequestContext context, String requestCode, InvRequestLineDTO dto) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return InvRequestLine.builder()
                .id(dto.getId() != null ? dto.getId() : SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestCode(requestCode)
                .itemCode(dto.getItemCode())
                .reqQuantity(dto.getReqQuantity() != null ? BigDecimal.valueOf(dto.getReqQuantity()) : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(dto.getUnit())
                .warehouseCode(dto.getWarehouseCode())
                .locationCode(dto.getLocationCode())
                .lotCode(dto.getLotCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }
}
