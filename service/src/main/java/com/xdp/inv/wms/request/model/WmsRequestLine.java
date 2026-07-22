package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Entity đại diện cho Chi tiết Dòng của Yêu cầu Kho WMS (Layer 3 - Request Planning Layer).
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_request_line", indexes = {
        @Index(name = "idx_wms_req_line_code", columnList = "companyId, headerCode"),
        @Index(name = "idx_wms_req_line_item", columnList = "companyId, itemId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestLine extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "header_id", nullable = false)
    Long headerId;

    @Column(name = "header_code", length = 50)
    String headerCode;

    Long itemId;

    @Column(length = 50)
    String itemType;

    @Column(nullable = false)
    BigDecimal reqQuantity;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    @Column(length = 20)
    String secondaryUnit;

    BigDecimal secondaryQuantity;

    BigDecimal unitPrice;

    BigDecimal amount;

    Long siteId;

    Long warehouseId;

    Long locationId;

    Long toSiteId;

    Long toWarehouseId;

    Long toLocationId;

    Long lotId;

    @Column(name = "ref_header_code", length = 50)
    String refHeaderCode;

    @Column(name = "ref_code", length = 50)
    String refCode;

    Long refLineId;

    @Column(columnDefinition = "TEXT")
    String description;

    public String getRequestCode() {
        return headerCode;
    }

    public void setRequestCode(String requestCode) {
        this.headerCode = requestCode;
    }

    public static WmsRequestLine of(RequestContext context, String headerCode, InvTransactionDTO tx) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsRequestLine.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .headerCode(headerCode)
                .reqQuantity(tx.getQuantity())
                .executedQuantity(BigDecimal.ZERO)
                .unit(tx.getUnit())
                .refHeaderCode(tx.getRefHeaderCode())
                .refCode(tx.getRefCode())
                .refLineId(tx.getRefId())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }

    public static WmsRequestLine of(RequestContext context, String headerCode, WmsRequestLineDTO dto) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String code = dto.getHeaderCode() != null ? dto.getHeaderCode() : (dto.getRequestCode() != null ? dto.getRequestCode() : headerCode);
        return WmsRequestLine.builder()
                .id(dto.getId() != null ? dto.getId() : SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .headerId(dto.getHeaderId())
                .headerCode(code)
                .itemType(dto.getItemType())
                .reqQuantity(dto.getReqQuantity() != null ? BigDecimal.valueOf(dto.getReqQuantity()) : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(dto.getUnit())
                .secondaryUnit(dto.getSecondaryUnit())
                .secondaryQuantity(dto.getSecondaryQuantity() != null ? BigDecimal.valueOf(dto.getSecondaryQuantity()) : null)
                .unitPrice(dto.getUnitPrice() != null ? BigDecimal.valueOf(dto.getUnitPrice()) : null)
                .amount(dto.getAmount() != null ? BigDecimal.valueOf(dto.getAmount()) : null)
                .refHeaderCode(dto.getRefHeaderCode())
                .refCode(dto.getRefCode())
                .refLineId(dto.getRefLineId())
                .description(dto.getDescription())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }
}
