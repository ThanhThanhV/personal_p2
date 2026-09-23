package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.response.WarehouseResponse;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Entity đại diện cho Chi tiết Dòng của Yêu cầu Kho WMS (Layer 3 - Request Planning Layer).
 */
/**
 * Bảng chi tiết số lượng và chiều tồn của yêu cầu kho WMS.
 *
 * <p>Mỗi dòng xác định hàng hóa, site, kho, vị trí/lô hoạch định và theo dõi
 * số lượng yêu cầu so với số lượng đã nhập hoặc xuất thực tế.</p>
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
        @Index(name = "idx_wms_req_line_item", columnList = "companyId, itemId"),
        @Index(name = "idx_wms_req_line_prd_ord", columnList = "companyId, prdOrdId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestLine extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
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

    @Column(nullable = false)
    @Builder.Default
    BigDecimal cancelledQuantity = BigDecimal.ZERO;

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

    String refType;

    @Column(name = "ref_header_code", length = 50)
    String refHeaderCode;

    Long refId;

    @Column(name = "prd_ord_id")
    Long prdOrdId;

    @Column(name = "prd_ord_code", length = 50)
    String prdOrdCode;

    @Column(columnDefinition = "TEXT")
    String description;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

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
                .isNew(true)
                .companyId(context.getCompanyId())
                .headerCode(headerCode)
                .reqQuantity(tx.getQuantity())
                .executedQuantity(BigDecimal.ZERO)
                .cancelledQuantity(BigDecimal.ZERO)
                .unit(tx.getUnit())
                .refType(tx.getRefType())
                .refHeaderCode(tx.getRefHeaderCode())
                .refId(tx.getRefId())
                .prdOrdId(tx.getPrdOrdId())
                .prdOrdCode(tx.getPrdOrdCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                //.version(0L)
                .build();
    }

    public static WmsRequestLine of(RequestContext context, String headerCode, WmsRequestLineDTO dto) {
        return fromDTO(context, headerCode, dto, false);
    }

    public static WmsRequestLine ofNew(RequestContext context, String headerCode, WmsRequestLineDTO dto) {
        return fromDTO(context, headerCode, dto, true);
    }

    /**
     * Tạo dòng REQ-GI mới khi amendment được duyệt.
     */
    public static WmsRequestLine fromAmendment(
            RequestContext context,
            WmsRequestHeader header,
            WmsOutboundAmendmentLine amendmentLine
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsRequestLine.builder()
                .isNew(true)
                .companyId(context.getCompanyId())
                .headerId(header.getId())
                .headerCode(header.getCode())
                .itemId(amendmentLine.getItemId())
                .siteId(amendmentLine.getSiteId())
                .warehouseId(amendmentLine.getWarehouseId())
                .locationId(amendmentLine.getLocationId())
                .lotId(amendmentLine.getLotId())
                .reqQuantity(amendmentLine.getNewQuantity())
                .executedQuantity(BigDecimal.ZERO)
                .cancelledQuantity(BigDecimal.ZERO)
                .unit(amendmentLine.getUnit())
                .description(amendmentLine.getDescription())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    private static WmsRequestLine fromDTO(
            RequestContext context,
            String headerCode,
            WmsRequestLineDTO dto,
            boolean forceNew
    ) {
        boolean isNew = forceNew || dto.getId() == null;
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String code = dto.getHeaderCode() != null ? dto.getHeaderCode() : (dto.getRequestCode() != null ? dto.getRequestCode() : headerCode);
        return WmsRequestLine.builder()
                .isNew(isNew)
                .id(isNew ? null : dto.getId())
                .companyId(context.getCompanyId())
                .headerId(dto.getHeaderId())
                .headerCode(code)
                .itemId(dto.getItemId())
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .locationId(dto.getLocationId())
                .toSiteId(dto.getToSiteId())
                .toWarehouseId(dto.getToWarehouseId())
                .toLocationId(dto.getToLocationId())
                .lotId(dto.getLotId())
                .itemType(dto.getItemType())
                .reqQuantity(dto.getReqQuantity() != null ? BigDecimal.valueOf(dto.getReqQuantity()) : BigDecimal.ZERO)
                .executedQuantity(dto.getExecutedQuantity() != null ? BigDecimal.valueOf(dto.getExecutedQuantity()) : BigDecimal.ZERO)
                .cancelledQuantity(dto.getCancelledQuantity() != null ? BigDecimal.valueOf(dto.getCancelledQuantity()) : BigDecimal.ZERO)
                .unit(dto.getUnit())
                .secondaryUnit(dto.getSecondaryUnit())
                .secondaryQuantity(dto.getSecondaryQuantity() != null ? BigDecimal.valueOf(dto.getSecondaryQuantity()) : null)
                .unitPrice(dto.getUnitPrice() != null ? BigDecimal.valueOf(dto.getUnitPrice()) : null)
                .amount(dto.getAmount() != null ? BigDecimal.valueOf(dto.getAmount()) : null)
                .refType(dto.getRefType())
                .refHeaderCode(dto.getRefHeaderCode())
                .refId(dto.getRefId())
                .prdOrdId(dto.getPrdOrdId())
                .prdOrdCode(dto.getPrdOrdCode())
                .description(dto.getDescription())
                .status(dto.getStatus() != null ? dto.getStatus() : ApplicationConstants.STATUS_NEW)
                .createBy(isNew ? creator : dto.getCreateBy())
                .updateBy(creator)
                .createDate(isNew ? now : dto.getCreateDate())
                .modifiedDate(now)
                //.version(isNew ? 0L : dto.getVersion())
                .build();
    }

    public void updateFromDTO(RequestContext context, WmsRequestLineDTO dto) {
        if (dto == null) return;
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (dto.getItemId() != null) this.itemId = dto.getItemId();
        if (dto.getSiteId() != null) this.siteId = dto.getSiteId();
        if (dto.getWarehouseId() != null) this.warehouseId = dto.getWarehouseId();
        if (dto.getLocationId() != null) this.locationId = dto.getLocationId();
        if (dto.getToSiteId() != null) this.toSiteId = dto.getToSiteId();
        if (dto.getToWarehouseId() != null) this.toWarehouseId = dto.getToWarehouseId();
        if (dto.getToLocationId() != null) this.toLocationId = dto.getToLocationId();
        if (dto.getLotId() != null) this.lotId = dto.getLotId();
        if (dto.getItemType() != null) this.itemType = dto.getItemType();
        if (dto.getReqQuantity() != null) this.reqQuantity = BigDecimal.valueOf(dto.getReqQuantity());
        if (dto.getExecutedQuantity() != null) this.executedQuantity = BigDecimal.valueOf(dto.getExecutedQuantity());
        if (dto.getCancelledQuantity() != null) this.cancelledQuantity = BigDecimal.valueOf(dto.getCancelledQuantity());
        if (dto.getUnit() != null) this.unit = dto.getUnit();
        if (dto.getSecondaryUnit() != null) this.secondaryUnit = dto.getSecondaryUnit();
        if (dto.getSecondaryQuantity() != null) this.secondaryQuantity = BigDecimal.valueOf(dto.getSecondaryQuantity());
        if (dto.getUnitPrice() != null) this.unitPrice = BigDecimal.valueOf(dto.getUnitPrice());
        if (dto.getAmount() != null) this.amount = BigDecimal.valueOf(dto.getAmount());
        if (dto.getRefType() != null) this.refType = dto.getRefType();
        if (dto.getRefHeaderCode() != null) this.refHeaderCode = dto.getRefHeaderCode();
        if (dto.getRefId() != null) this.refId = dto.getRefId();
        if (dto.getPrdOrdId() != null || dto.getPrdOrdCode() != null) {
            this.prdOrdId = dto.getPrdOrdId();
            this.prdOrdCode = dto.getPrdOrdCode() == null
                    || dto.getPrdOrdCode().isBlank()
                    ? null
                    : dto.getPrdOrdCode();
        }
        if (dto.getDescription() != null) this.description = dto.getDescription();
        if (dto.getStatus() != null) this.setStatus(dto.getStatus());
        this.setUpdateBy(updater);
        this.setModifiedDate(now);
    }

    public WmsRequestLineDTO toDTO(ItemDTO item, SiteDTO site, SiteDTO toSite,
                                   WarehouseDTO wh, WarehouseDTO toWh,
                                   WarehouseResponse loc, WarehouseResponse toLoc,
                                   LotMasterDTO lot) {
        return WmsRequestLineDTO.builder()
                .id(this.getId())
                .headerId(this.getHeaderId())
                .requestCode(this.getHeaderCode())
                .headerCode(this.getHeaderCode())
                .itemId(this.getItemId())
                .siteId(this.getSiteId())
                .warehouseId(this.getWarehouseId())
                .locationId(this.getLocationId())
                .toSiteId(this.getToSiteId())
                .toWarehouseId(this.getToWarehouseId())
                .toLocationId(this.getToLocationId())
                .lotId(this.getLotId())
                .itemCode(item != null ? item.getCode() : null)
                .siteCode(site != null ? site.getCode() : null)
                .toSiteCode(toSite != null ? toSite.getCode() : null)
                .warehouseCode(wh != null ? wh.getCode() : null)
                .locationCode(loc != null ? loc.getCode() : null)
                .toWarehouseCode(toWh != null ? toWh.getCode() : null)
                .toLocationCode(toLoc != null ? toLoc.getCode() : null)
                .lotCode(lot != null ? lot.getCode() : null)
                .itemType(this.getItemType())
                .reqQuantity(this.getReqQuantity() != null ? this.getReqQuantity().doubleValue() : 0.0)
                .executedQuantity(this.getExecutedQuantity() != null ? this.getExecutedQuantity().doubleValue() : 0.0)
                .cancelledQuantity(this.getCancelledQuantity() != null ? this.getCancelledQuantity().doubleValue() : 0.0)
                .unit(this.getUnit())
                .secondaryUnit(this.getSecondaryUnit())
                .secondaryQuantity(this.getSecondaryQuantity() != null ? this.getSecondaryQuantity().doubleValue() : null)
                .unitPrice(this.getUnitPrice() != null ? this.getUnitPrice().doubleValue() : null)
                .amount(this.getAmount() != null ? this.getAmount().doubleValue() : null)
                .refType(this.getRefType())
                .refHeaderCode(this.getRefHeaderCode())
                .refId(this.getRefId())
                .prdOrdId(this.getPrdOrdId())
                .prdOrdCode(this.getPrdOrdCode())
                .description(this.getDescription())
                .status(this.getStatus())
                .createBy(this.getCreateBy())
                .updateBy(this.getUpdateBy())
                .createDate(this.getCreateDate())
                .modifiedDate(this.getModifiedDate())
                .build();
    }
}
