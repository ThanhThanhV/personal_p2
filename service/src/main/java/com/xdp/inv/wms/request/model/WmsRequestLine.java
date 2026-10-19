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
 * Dòng nhu cầu hàng hóa, lưu tại bảng {@code wms_request_line}.
 *
 * <p>Một {@link WmsRequestHeader} có nhiều dòng. Một dòng có thể được thực hiện
 * qua nhiều chứng từ, task, lô và lần giao hàng; số lượng đã lập kế hoạch/claim
 * được theo dõi riêng tại {@link WmsRequestFulfillment}.</p>
 *
 * <p>Với REQ-GI, {@code lotId} có giá trị là yêu cầu đích danh; để trống thì hệ
 * thống chọn lô theo phương pháp xuất khi lập Picking. Không ghi đè dòng AUTO
 * bằng một lô tự chọn, vì một nhu cầu có thể được tách thành nhiều lô. Lô kế
 * hoạch lưu ở task line, lô thực lấy lưu ở picking execution.</p>
 *
 * <p>Lưu dòng chỉ kiểm tra tồn; gửi duyệt mới giữ tồn. {@code executedQuantity}
 * phản ánh lượng GR/GI/TRANSFER đã ghi nhận thực hiện theo lifecycle tương ứng,
 * không phải lượng Picking đã quét và không phải lượng đang giữ.</p>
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

    /** ID WmsRequestHeader trong cùng company; là liên kết đầu phiếu. */
    @Column(name = "header_id", nullable = false)
    Long headerId;

    /** Mã đầu phiếu phục vụ tham chiếu; không thay thế headerId. */
    @Column(name = "header_code", length = 50)
    String headerCode;

    Long itemId;

    @Column(length = 50)
    String itemType;

    /** Tổng nhu cầu hiện tại, có thể được điều chỉnh qua amendment đã duyệt. */
    @Column(nullable = false)
    BigDecimal reqQuantity;

    /** Lượng đã nhận/xuất/điều chuyển; không tăng chỉ vì lập hay duyệt Picking. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    /** Phần nhu cầu đã đóng/hủy; inbound dùng khi đóng phần chưa nhận. */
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

    /** Site/kho nhận của REQ-GR, hoặc site/kho nguồn của REQ-GI/REQ-TRANSFER. */
    Long siteId;

    Long warehouseId;

    /** Vị trí theo nhu cầu/bucket chính thức; không mặc định là vị trí thực lấy. */
    Long locationId;

    /** Chiều đích của yêu cầu điều chuyển; không phải bucket nguồn đang giữ tồn. */
    Long toSiteId;

    Long toWarehouseId;

    Long toLocationId;

    /** Lô chỉ định; REQ-GI null là tự chọn lô, không có nghĩa là xuất không lô. */
    Long lotId;

    /** Loại/mã/ID dòng nghiệp vụ tạo nhu cầu, ví dụ dòng PO cho REQ-GR. */
    String refType;

    @Column(name = "ref_header_code", length = 50)
    String refHeaderCode;

    Long refId;

    /** Liên kết lệnh sản xuất nếu nhu cầu phát sinh từ sản xuất. */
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
     * Tạo dòng REQ-GI mới khi amendment được duyệt; service xử lý giữ tồn sau đó.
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
