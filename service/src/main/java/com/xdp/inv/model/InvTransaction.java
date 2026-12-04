package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;


/**
 * Dòng chứng từ kho chính thức, liên kết {@link InvHeader} và chi tiết lô.
 *
 * <p>Trong luồng WMS, refId của GR/GI có thể trỏ đến WmsRequestLine. GI tạo từ
 * Picking giữ lô và bucket chính thức của execution; vị trí tại đây không được
 * tự thay bằng vị trí lấy/staging vật lý. {@link LotTransaction} giữ chi tiết
 * lô để ghi sổ và xem lại, không thay bằng tổng số lượng của request.</p>
 *
 * <p>UI chọn execution thì ID được lưu trong pickingExecutionId ngay lúc
 * lưu GI. Gửi duyệt mới claim qua allocation/fulfillment và picking issue link.
 * Snapshot lựa chọn không là reservation và không cho phép tự thay execution
 * khác nếu lượng đã chọn không còn đủ.</p>
 */
@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_transaction_idx_inv_header_id", columnList = "companyId, invHeaderId"),
        @Index(name = "inv_transaction_idx_code", columnList = "companyId, code"),
        @Index(name = "inv_transaction_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "inv_transaction_idx_pricing_method", columnList = "companyId, pricingMethod"),
        @Index(name = "inv_transaction_idx_state", columnList = "companyId, state"),
        @Index(name = "inv_transaction_idx_status", columnList = "companyId, status"),
        @Index(name = "inv_transaction_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "inv_transaction_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "inv_transaction_idx_selected_lot_catalog",
                columnList = "companyId, selectedLotCatalogId"),
        @Index(name = "idx_inv_transaction_prd_ord", columnList = "companyId, prdOrdId"),
        @Index(name = "inv_transaction_idx_ref", columnList = "companyId, refType, refId"),
        @Index(name = "inv_transaction_idx_audit_ref_id", columnList = "companyId, refId"),
        @Index(name = "inv_transaction_idx_audit_ref_header", columnList = "companyId, refHeaderCode"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvTransaction extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Column(length = 50)
    String code;

    @Column(nullable = false)
    Long invHeaderId;

    /**
     * Lô của dòng chứng từ; GI từ Picking giữ đúng lô thực lấy, không chọn lại.
     */
    Long lotId;

    /**
     * Snapshot cách cấp lô tại lần lưu dòng; không đọc lại Item khi chứng từ đã duyệt.
     */
    @Column(name = "use_manual_lot", nullable = false)
    @Builder.Default
    Boolean useManualLot = false;

    /**
     * Catalog được người dùng chọn cho MANUAL; null với AUTO.
     */
    @Column(name = "selected_lot_catalog_id")
    Long selectedLotCatalogId;

    @Column(nullable = false)
    Long itemId;

    /**
     * Pricing method resolved when the transaction was created.
     */
    String pricingMethod;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    // Tài khoản ghi có
    String credit;

    // Tài khoản ghi nợ
    String debit;

    // Hệ thống tài khoản
    Long coaId;

    // Sổ kế toán
    Long sobId;

    /**
     * Vị trí bucket tồn chính thức; khác sourceLocationId/targetLocationId của execution.
     */
    Long locationId;

    Long toSiteId;

    Long toWarehouseId;

    Long toLocationId;

    // Đường dẫn Vị trí trong kho
    String locationPath;

    // Loại Vị trí trong kho
    String locationType;

    /**
     * ID dòng nguồn theo nghiệp vụ; GI từ REQ-GI giữ ID WmsRequestLine tại đây.
     */
    Long refId;

    String refCode;

    /**
     * Mã đầu phiếu nguồn, không phải mã task Picking thay thế liên kết request.
     */
    String refHeaderCode;

    /**
     * Loại tham chiếu của dòng giao dịch, ví dụ AUDIT; không lấy từ header.
     */
    @Column(name = "ref_type", length = 50)
    String refType;

    /**
     * Lượt lấy hàng được chọn cho dòng GI, do backend kiểm tra và gán khi lưu.
     * Null khi không qua Picking hoặc dữ liệu cũ chưa lưu lựa chọn. Trường này
     * chưa giữ lượng; wms_picking_issue_link ghi lượng claim khi gửi duyệt.
     */
    @Column(name = "picking_execution_id")
    Long pickingExecutionId;

    @Column(name = "prd_ord_id")
    Long prdOrdId;

    @Column(name = "prd_ord_code", length = 50)
    String prdOrdCode;

    @Column(precision = 38, scale = 6)
    BigDecimal quantity;

    /**
     * Lượng GR còn phải nhập tại lần nhận này; chốt khi ghi sổ, không phải số dư hiện tại.
     */
    @Column(name = "receipt_order_quantity", precision = 38, scale = 8)
    BigDecimal receiptOrderQuantity;

    String unit;

    @Column(name = "base_quantity", precision = 38, scale = 12)
    BigDecimal baseQuantity;

    @Column(name = "base_unit")
    String unitBase; // Base Unit

    /**
     * Compatibility accessor for callers using the database-oriented name.
     */
    public String getBaseUnit() {
        return unitBase;
    }

    Long itemPackagingId;

    String packagingCode;

    String packagingBarcode;

    String packagingSelectionSource;

    @Column(precision = 38, scale = 6)
    BigDecimal unitCost;

    /**
     * Giá tiêu chuẩn được chụp tại thời điểm phát sinh giao dịch.
     * Trường này độc lập với unitCost: unitCost luôn là giá thực tế của chứng từ.
     */
    @Column(precision = 38, scale = 6)
    BigDecimal standardCost;

    // Total amount = unitCost * quantity
    @Column(precision = 38, scale = 6)
    BigDecimal totalAmount;

    /**
     * Chênh lệch tổng hợp của MANUAL_SPECIFIC_COST:
     * totalAmount - SUM(lotTransaction.quantity * lotTransaction.unitCostAtTime).
     */
    @Column(name = "cost_variance_amount", precision = 38, scale = 6)
    BigDecimal costVarianceAmount;

    // Giá trị chênh lệch dùng cho Điều chỉnh
    @Column(precision = 38, scale = 6)
    BigDecimal adjustDiffAmount;

    String state;

    @Column(columnDefinition = "TEXT")
    String description;

    @Column(name = "manufactured_at")
    Instant manufacturedAt;

    @Column(name = "expired_at")
    Instant expiredAt;

    // flag hàng KM
    Boolean isDiscountItem;

    /**
     * Dữ liệu snapshot riêng của dòng giao dịch.
     *
     * <p>Serial lưu cấu hình Item tại đây để phiếu đang chờ duyệt không bị thay
     * đổi hành vi khi người dùng bật/tắt serial trên danh mục Item. Trường này
     * do backend quản lý, không nhận giá trị serialPolicy từ payload UI.</p>
     *
     * <p>Tham chiếu Picking dùng cột pickingExecutionId riêng. Lưu/sửa lựa chọn
     * đó không thay đổi các snapshot trong map này.</p>
     */
    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> data;

    /**
     * Điều chỉnh số lượng kế hoạch của dòng GI trước khi phiếu được post.
     */
    public void adjustPendingQuantity(
            RequestContext context,
            BigDecimal adjustedQuantity
    ) {
        BigDecimal previousQuantity = this.quantity;
        if (this.baseQuantity != null
                && previousQuantity != null
                && previousQuantity.compareTo(BigDecimal.ZERO) != 0) {
            this.baseQuantity = adjustedQuantity
                    .multiply(this.baseQuantity)
                    .divide(previousQuantity, MathContext.DECIMAL128);
        }
        this.quantity = adjustedQuantity;
        this.totalAmount = adjustedQuantity.multiply(
                Optional.ofNullable(this.unitCost).orElse(BigDecimal.ZERO)
        );
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(
                context.getRequestTime() != null
                        ? context.getRequestTime()
                        : Instant.now()
        );
    }

    /**
     * Tạo dòng giao dịch điều chuyển vị trí từ kết quả thực hiện task cất hàng.
     */
    public static InvTransaction locationTransfer(
            RequestContext context,
            InvHeader header,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long sourceLocationId,
            Long lotId,
            BigDecimal quantity,
            String unit
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .invHeaderId(header.getId())
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .locationId(sourceLocationId)
                .quantity(quantity)
                .unit(unit)
                .baseQuantity(quantity)
                .unitBase(unit)
                .lotId(lotId)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    public BigDecimal getTotalAmount() {
        BigDecimal quantity = Optional.ofNullable(this.quantity).orElse(BigDecimal.ZERO);
        BigDecimal unitCost = Optional.ofNullable(this.unitCost).orElse(BigDecimal.ZERO);
        return quantity.multiply(unitCost);
    }

    /**
     * Lấy tiền thực đã lưu để đối soát snapshot, không tính lại và che sai lệch DB.
     */
    @Transient
    @JsonIgnore
    public BigDecimal getStoredTotalAmount() {
        return this.totalAmount;
    }

    public static InvTransaction cloneForLot(
            RequestContext context,
            InvHeader header,
            LotMaster lotMaster,
            String pricingMethod
    ) {
        BigDecimal quantity = Optional.ofNullable(lotMaster.getQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal unitCost = Optional.ofNullable(lotMaster.getUnitCost()).orElse(BigDecimal.ZERO);

        Long id = SnowflakeId.getInstance().nextId();
        return InvTransaction.builder()
                .id(id)
                .invHeaderId(header.getId())
                .lotId(lotMaster.getId())
                .useManualLot(lotMaster.getLotBindingId() != null)
                .selectedLotCatalogId(lotMaster.getLotCatalogId())
                .itemId(lotMaster.getItemId())
                .pricingMethod(ApplicationConstants.PricingMethod.canonicalValue(pricingMethod))
                .siteId(lotMaster.getSiteId())
                .warehouseId(lotMaster.getWarehouseId())
                .locationId(lotMaster.getLocationId())
                .locationType(lotMaster.getLocationType())
                .quantity(quantity)
                .unit(lotMaster.getUnit())
                .baseQuantity(quantity)
                .unitBase(lotMaster.getUnit())
                .unitCost(unitCost)
                .standardCost(null)
                .totalAmount(quantity.multiply(unitCost))
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public static InvTransaction ofDocumentCancel(RequestContext context, InvHeaderDTO oldHeader,
                                                  InvHeader cancelHeader, InvTransactionDTO transactionDTO) {
        return InvTransaction
                .builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(cancelHeader.getId())
                .lotId(transactionDTO.getLotId())
                .manufacturedAt(transactionDTO.getManufacturedAt()).expiredAt(transactionDTO.getExpiredAt())
                .data(transactionDTO.getData())
                .useManualLot(Boolean.TRUE.equals(transactionDTO.getUseManualLot()))
                .selectedLotCatalogId(transactionDTO.getSelectedLotCatalogId())
                .itemId(transactionDTO.getItemId())
                .pricingMethod(ApplicationConstants.PricingMethod.canonicalValue(transactionDTO.getPricingMethod()))
                .siteId(transactionDTO.getSiteId())
                .warehouseId(transactionDTO.getWarehouseId())
                .credit(transactionDTO.getCredit())
                .debit(transactionDTO.getDebit())
                .coaId(transactionDTO.getCoaId())
                .sobId(transactionDTO.getSobId())
                .locationId(transactionDTO.getLocationId())
                .toSiteId(transactionDTO.getToSiteId())
                .toWarehouseId(transactionDTO.getToWarehouseId())
                .toLocationId(transactionDTO.getToLocationId())
                .locationPath(transactionDTO.getLocationPath())
                .locationType(transactionDTO.getLocationType())
                .refHeaderCode(oldHeader.getCode())
                .refCode(transactionDTO.getCode())
                .refId(transactionDTO.getId())
                .refType(transactionDTO.getRefType())
                .prdOrdId(transactionDTO.getPrdOrdId())
                .prdOrdCode(transactionDTO.getPrdOrdCode())
                .quantity(transactionDTO.getQuantity())
                .unit(transactionDTO.getUnit())
                .baseQuantity(transactionDTO.getBaseQuantity())
                .unitBase(transactionDTO.getUnitBase())
                .itemPackagingId(transactionDTO.getItemPackagingId())
                .packagingCode(transactionDTO.getPackagingCode())
                .packagingBarcode(transactionDTO.getPackagingBarcode())
                .packagingSelectionSource(transactionDTO.getPackagingSelectionSource())
                .unitCost(transactionDTO.getUnitCost())
                .standardCost(transactionDTO.getStandardCost())
                .totalAmount(transactionDTO.getTotalAmount())
                // Quantity/amount của DOCUMENT-CANCEL giữ trị tuyệt đối và được định
                // chiều bằng header; riêng variance là đại lượng chênh lệch có dấu
                // nên phải đảo dấu đại số để đối soát source + cancel = 0.
                .costVarianceAmount(transactionDTO.getCostVarianceAmount() == null
                        ? null : transactionDTO.getCostVarianceAmount().negate())
                .state(transactionDTO.getState())
                .description(transactionDTO.getDescription())
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public void update(RequestContext context, InvTransactionDTO dto) {
        // this.invHeaderId = dto.getInvHeaderId();
        boolean itemChanged = !Objects.equals(this.itemId, dto.getItemId());
        this.itemId = dto.getItemId();
        // Không ghi đè snapshot khi chỉ sửa thông tin của cùng một Item.
        if (itemChanged || this.pricingMethod == null) {
            this.pricingMethod = ApplicationConstants.PricingMethod.canonicalValue(dto.getPricingMethod());
        }
        this.siteId = dto.getSiteId();
        this.warehouseId = dto.getWarehouseId();
        this.credit = dto.getCredit();
        this.debit = dto.getDebit();
        this.coaId = dto.getCoaId();
        this.sobId = dto.getSobId();
        this.locationId = dto.getLocationId();
        this.toSiteId = dto.getToSiteId();
        this.toWarehouseId = dto.getToWarehouseId();
        this.toLocationId = dto.getToLocationId();
        this.locationPath = dto.getLocationPath();
        this.locationType = dto.getLocationType();
        this.quantity = dto.getQuantity();
        if (dto.getReceiptOrderQuantity() != null) {
            this.receiptOrderQuantity = dto.getReceiptOrderQuantity();
        }
        this.unit = dto.getUnit();
        this.baseQuantity = dto.getBaseQuantity();
        this.unitBase = dto.getUnitBase();
        this.itemPackagingId = dto.getItemPackagingId();
        this.packagingCode = dto.getPackagingCode();
        this.packagingBarcode = dto.getPackagingBarcode();
        this.packagingSelectionSource = dto.getPackagingSelectionSource();
        this.unitCost = dto.getUnitCost();
        if (itemChanged || this.standardCost == null) {
            this.standardCost = dto.getStandardCost();
        }
        this.totalAmount = dto.getTotalAmount();
        this.costVarianceAmount = dto.getCostVarianceAmount();
        this.state = dto.getState();
        this.description = dto.getDescription();
        this.lotId = dto.getLotId();
        this.manufacturedAt = dto.getManufacturedAt();
        this.expiredAt = dto.getExpiredAt();
        // DTO mac dinh co map rong; khong xoa snapshot khi chi doi tham chieu Picking.
        if (dto.getData() != null && !dto.getData().isEmpty()) {
            this.data = dto.getData();
        }
        this.useManualLot = Boolean.TRUE.equals(dto.getUseManualLot());
        this.selectedLotCatalogId = dto.getSelectedLotCatalogId();
        // DTO tính toán có thể thiếu tham chiếu; không xóa lựa chọn đã lưu.
        if (dto.getPickingExecutionId() != null) {
            this.pickingExecutionId = dto.getPickingExecutionId();
        }
        this.prdOrdId = dto.getPrdOrdId();
        this.prdOrdCode = dto.getPrdOrdCode();

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void updateSite(RequestContext context, String transaction, Long siteId) {
        ApplicationConstants.TransactionType transactionType =
                ApplicationConstants.TransactionType.fromValue(transaction);
        if (transactionType == ApplicationConstants.TransactionType.GI) {
            this.quantity = null;
            this.totalAmount = null;
        }
        if (transactionType == ApplicationConstants.TransactionType.ADJ_IN
                || transactionType == ApplicationConstants.TransactionType.ADJ_OUT) {
            this.quantity = null;
            this.totalAmount = null;
            this.unitCost = null;
            this.refHeaderCode = null;
        }

        this.locationPath = null;
        this.locationType = null;

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

}
