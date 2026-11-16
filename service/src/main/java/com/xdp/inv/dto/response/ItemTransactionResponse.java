package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonRawValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Interface cho response của ItemTransaction
 */
public interface ItemTransactionResponse {

    BigDecimal getAvailable();

    String getBaseUnit();

    /**
     * Lấy ID của transaction
     */
    @Schema(description = "Internal ID of the inventory-transaction row")
    Long getId();

    @Schema(description = "Ngày sản xuất ghi nhận trên dòng nhập; không suy ra từ Item hiện tại", type = "string",
            format = "date-time", example = "2026-09-30T17:00:00Z", nullable = true)
    Instant getManufacturedAt();

    @Schema(description = "Mốc hết hạn loại trừ của dòng nhập. HSD 31/10/2026 dùng hết ngày, lưu 01/11/2026 00:00 "
            + "theo Asia/Ho_Chi_Minh.", type = "string", format = "date-time", example = "2026-10-31T17:00:00Z",
            nullable = true)
    Instant getExpiredAt();

    @Schema(description = "External or source document-line ID referenced by the inventory transaction")
    Long getRefId();

    String getRefCode();

    String getRefHeaderCode();

    @Schema(description = "Internal inventory-header ID that owns the transaction")
    Long getInvHeaderId();

    /**
     * Lấy tên của item
     */
    String getItemName();

    @Schema(description = "Internal item ID of the inventory transaction")
    Long getItemId();

    /**
     * Lấy mã của item
     */
    String getItemCode();

    /**
     * Phuong thuc tinh gia
     */
    String getItemPricingMethod();

    @Schema(description = "Item có bắt buộc quản lý lô hay không")
    Boolean getLotManaged();

    @Schema(description = "Item có bắt buộc quản lý từng đơn vị bằng serial hay không")
    Boolean getItemSerialRequired();

    @Schema(description = "Item dùng serial vật lý của nhà cung cấp/người dùng hay không")
    Boolean getItemSerialSupplierRequired();

    @Schema(description = "Internal site or branch ID of the inventory transaction")
    Long getSiteId();

    String getSiteCode();

    @Schema(description = "Internal warehouse ID of the inventory transaction")
    Long getWarehouseId();

    String getWarehouseCode();

    Long getToSiteId();

    String getToSiteCode();

    Long getToWarehouseId();

    String getToWarehouseCode();

    Long getToLocationId();

    String getToLocationCode();

    String getLocationPath();

    /**
     * Lấy ID của site nguồn
     */
    // Long getFromSite();

    /**
     * Lấy ID của warehouse nguồn
     */
    // Long getFromWarehouse();

    /**
     * Lấy ID của site đích
     */
    // Long getToSite();

    /**
     * Lấy ID của warehouse đích
     */
    // Long getToWarehouse();

    /**
     * Ma cua Vi tri trong Kho
     */
    String getLocationCode();

    @Schema(description = "Internal warehouse-location ID; null when the transaction is recorded at warehouse level")
    Long getLocationId();

    /**
     * Loai cua Vi tri trong Kho
     */
    String getLocationType();

    String getLotCode();

    @Schema(description = "Internal lot-master ID referenced by the inventory transaction")
    Long getLotId();

    @Schema(description = "Snapshot cách cấp lô của dòng: true dùng Catalog thủ công, false tự sinh")
    Boolean getUseManualLot();

    @Schema(description = "ID Lot Catalog đã chọn; chỉ có với dòng MANUAL")
    Long getSelectedLotCatalogId();

    @Schema(description = "Mã Lot Catalog đã chọn; chỉ có với dòng MANUAL")
    String getSelectedLotCatalogCode();

    @Schema(description = "Chart-of-accounts ID used for accounting classification")
    Long getCoaId();

    @Schema(description = "Set-of-books or ledger ID used for accounting posting")
    Long getSobId();

    String getDebit();

    String getCredit();

    /**
     * Lấy số lượng
     */
    BigDecimal getQuantity();

    BigDecimal getReceiptOrderQuantity();

    /**
     * Lấy đơn vị
     */
    String getUnit();

    @Schema(description = "Internal item-packaging ID applied to the transaction quantity and unit")
    Long getItemPackagingId();

    String getPackagingCode();

    String getPackagingBarcode();

    String getPackagingSelectionSource();

    /**
     * Lấy đơn giá
     */
    BigDecimal getUnitCost();

    /**
     * Lấy tổng tiền (unitCost * quantity)
     */
    BigDecimal getTotalAmount();

    BigDecimal getCostVarianceAmount();

    // Gia tri chenh lech dung cho Dieu chinh
    BigDecimal getAdjustDiffAmount();

    /**
     * Lấy trạng thái
     */
    String getState();

    String getDescription();

    String getCreateBy();

    String getUpdateBy();

    Instant getCreateDate();

    Instant getModifiedDate();

    @JsonRawValue
    String getLotInfo();

    @JsonRawValue
    String getExchanges();

    @JsonRawValue
    String getInfoExchanges();

    Boolean getIsDiscountItem();

}
