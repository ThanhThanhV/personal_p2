package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonRawValue;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "DTO Response chi tiết giao dịch vật tư kèm tên hiển thị làm giàu dữ liệu")
public class ItemTransactionResponseDTO implements ItemTransactionResponse {

    @Schema(description = "Số lượng khả dụng dùng nội bộ", hidden = true)
    @JsonIgnore
    BigDecimal available;

    @Schema(description = "Đơn vị cơ sở dùng nội bộ", hidden = true)
    @JsonIgnore
    String baseUnit;

    @Schema(description = "Item có quản lý lô theo cấu hình MD")
    Boolean lotManaged;

    @Schema(description = "ID dòng giao dịch")
    Long id;

    @Schema(description = "Ngày sản xuất ghi nhận trên dòng nhập; không suy ra từ Item hiện tại", type = "string",
            format = "date-time", example = "2026-09-30T17:00:00Z", nullable = true)
    Instant manufacturedAt;

    @Schema(description = "Mốc hết hạn loại trừ của dòng nhập. HSD 31/10/2026 dùng hết ngày, lưu 01/11/2026 00:00 "
            + "theo Asia/Ho_Chi_Minh.", type = "string", format = "date-time", example = "2026-10-31T17:00:00Z",
            nullable = true)
    Instant expiredAt;

    @Schema(description = "ID dòng tham chiếu chứng từ (PO/SO Line ID)")
    Long refId;

    @Schema(description = "Mã dòng tham chiếu chứng từ")
    String refCode;

    @Schema(description = "Mã đầu phiếu tham chiếu chứng từ")
    String refHeaderCode;

    @Schema(description = "ID đầu phiếu kho (InvHeader ID)")
    Long invHeaderId;

    @Schema(description = "Internal item ID of the inventory transaction")
    Long itemId;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, FEFO, LOT...)")
    String itemPricingMethod;

    @Builder.Default
    @Schema(description = "Item có bắt buộc quản lý từng đơn vị bằng serial hay không", defaultValue = "false")
    Boolean itemSerialRequired = false;

    @Builder.Default
    @Schema(description = "Item dùng serial vật lý của nhà cung cấp/người dùng hay không", defaultValue = "false")
    Boolean itemSerialSupplierRequired = false;

    @Schema(description = "Internal site or branch ID of the inventory transaction")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    @Schema(description = "Internal warehouse ID of the inventory transaction")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Tên kho hàng")
    String warehouseName;

    @Schema(description = "ID nhà máy / chi nhánh đích; chỉ có trên giao dịch điều chuyển")
    Long toSiteId;

    @Schema(description = "Mã nhà máy / chi nhánh đích; chỉ có trên giao dịch điều chuyển")
    String toSiteCode;

    @Schema(description = "Tên nhà máy / chi nhánh đích được làm giàu để hiển thị; chỉ có trên giao dịch điều chuyển")
    String toSiteName;

    @Schema(description = "ID kho đích; chỉ có trên giao dịch điều chuyển")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích; chỉ có trên giao dịch điều chuyển")
    String toWarehouseCode;

    @Schema(description = "Tên kho đích được làm giàu để hiển thị; chỉ có trên giao dịch điều chuyển")
    String toWarehouseName;

    @Schema(description = "ID vị trí kho đích; null khi giao dịch điều chuyển được ghi nhận ở cấp kho")
    Long toLocationId;

    @Schema(description = "Mã vị trí kho đích; null khi giao dịch điều chuyển được ghi nhận ở cấp kho")
    String toLocationCode;

    @Schema(description = "Tên vị trí kho đích được làm giàu để hiển thị; null khi giao dịch điều chuyển được ghi nhận ở cấp kho")
    String toLocationName;

    @Schema(description = "Internal warehouse-location ID; null when the transaction is recorded directly at warehouse level")
    Long locationId;

    @Schema(description = "Mã vị trí kho")
    String locationCode;

    @Schema(description = "Tên vị trí kho")
    String locationName;

    @Schema(description = "Loại vị trí kho (ZONE, RACK, ROW, BIN...)")
    String locationType;

    @Schema(description = "Đường dẫn vị trí kho lấy từ MD")
    String locationPath;

    @Schema(description = "Internal lot-master ID referenced by the inventory transaction")
    Long lotId;

    @Schema(description = "Mã số lô hàng")
    String lotCode;

    @Builder.Default
    @Schema(description = "Snapshot cách cấp lô của dòng: true dùng Catalog thủ công, false tự sinh",
            defaultValue = "false")
    Boolean useManualLot = false;

    @Schema(description = "ID Lot Catalog đã chọn; chỉ có với dòng MANUAL")
    Long selectedLotCatalogId;

    @Schema(description = "Mã Lot Catalog đã chọn; chỉ có với dòng MANUAL")
    String selectedLotCatalogCode;

    @Schema(description = "ID tài khoản kế toán (COA ID)")
    Long coaId;

    @Schema(description = "ID sổ sách kế toán (SOB ID)")
    Long sobId;

    @Schema(description = "Tài khoản kế toán Nợ")
    String debit;

    @Schema(description = "Tài khoản kế toán Có")
    String credit;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Số lượng nhập hàng tại lần nhận GR này, theo đơn vị dòng Kho")
    BigDecimal receiptOrderQuantity;

    @Schema(description = "Số lượng giao dịch PO")
    BigDecimal poQuantity;

    @Builder.Default
    @Schema(description = "Số lượng đã được lập kế hoạch trong các tác vụ cất hàng còn hiệu lực")
    BigDecimal plannedPutAwayQuantity = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Số lượng thực tế đã cất theo executedQuantity của tác vụ cất hàng")
    BigDecimal putAwayQuantity = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Số lượng còn chưa cất: max(quantity - putAwayQuantity, 0)")
    BigDecimal remainingPutAwayQuantity = BigDecimal.ZERO;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Ten Đơn vị tính giao dịch")
    String unitName;

    @Schema(description = "ID quy cách đóng gói")
    Long itemPackagingId;

    @Schema(description = "Mã quy cách đóng gói snapshot")
    String packagingCode;

    @Schema(description = "Barcode quy cách đóng gói snapshot")
    String packagingBarcode;

    @Schema(description = "Nguồn lựa chọn quy cách")
    String packagingSelectionSource;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    @Schema(description = "Tổng giá trị giao dịch (quantity * unitCost)")
    BigDecimal totalAmount;

    @Schema(description = "Chênh lệch giá vốn thủ công so với giá trị xuất kho theo giá gốc của lô")
    BigDecimal costVarianceAmount;

    @Schema(description = "Giá trị chênh lệch điều chỉnh (dành cho kiểm kê)")
    BigDecimal adjustDiffAmount;

    @Schema(description = "Trạng thái dòng giao dịch")
    String state;

    @Schema(description = "Mô tả / Ghi chú chi tiết")
    String description;

    @Schema(description = "Người tạo")
    String createBy;

    @Schema(description = "Người cập nhật")
    String updateBy;

    @Schema(description = "Thời gian tạo")
    Instant createDate;

    @Schema(description = "Thời gian cập nhật")
    Instant modifiedDate;

    @JsonRawValue
    @Schema(description = "Thông tin chi tiết của lô hàng dạng JSON String raw (id, quantity, available, unitCost)")
    String lotInfo;

    @JsonRawValue
    @Schema(description = "Danh sách các đơn vị quy đổi được chấp nhận dạng JSON Array String raw")
    String exchanges;

    @JsonRawValue
    @Schema(description = "Thông tin chi tiết tỷ lệ quy đổi và số lượng khả dụng tương ứng dạng JSON Array String raw")
    String infoExchanges;

    Boolean isDiscountItem;

    public static ItemTransactionResponseDTO of(ItemTransactionResponse source) {
        if (source == null) {
            return null;
        }
        return ItemTransactionResponseDTO.builder()
                .available(source.getAvailable()).baseUnit(source.getBaseUnit()).lotManaged(source.getLotManaged())
                .manufacturedAt(source.getManufacturedAt()).expiredAt(source.getExpiredAt())
                .id(source.getId())
                .refId(source.getRefId())
                .refCode(source.getRefCode())
                .refHeaderCode(source.getRefHeaderCode())
                .invHeaderId(source.getInvHeaderId())
                .itemId(source.getItemId())
                .itemName(source.getItemName())
                .itemCode(source.getItemCode())
                .itemPricingMethod(source.getItemPricingMethod())
                .itemSerialRequired(Boolean.TRUE.equals(source.getItemSerialRequired()))
                .itemSerialSupplierRequired(Boolean.TRUE.equals(source.getItemSerialSupplierRequired()))
                .siteId(source.getSiteId())
                .siteCode(source.getSiteCode())
                .warehouseId(source.getWarehouseId())
                .warehouseCode(source.getWarehouseCode())
                .toSiteId(source.getToSiteId())
                .toSiteCode(source.getToSiteCode())
                .toWarehouseId(source.getToWarehouseId())
                .toWarehouseCode(source.getToWarehouseCode())
                .toLocationId(source.getToLocationId())
                .toLocationCode(source.getToLocationCode())
                .locationId(source.getLocationId())
                .locationCode(source.getLocationCode())
                .locationType(source.getLocationType())
                .locationPath(source.getLocationPath())
                .lotId(source.getLotId())
                .lotCode(source.getLotCode())
                .useManualLot(Boolean.TRUE.equals(source.getUseManualLot()))
                .selectedLotCatalogId(source.getSelectedLotCatalogId())
                .selectedLotCatalogCode(source.getSelectedLotCatalogCode())
                .coaId(source.getCoaId())
                .sobId(source.getSobId())
                .debit(source.getDebit())
                .credit(source.getCredit())
                .quantity(source.getQuantity())
                .receiptOrderQuantity(source.getReceiptOrderQuantity())
                .unit(source.getUnit())
                .itemPackagingId(source.getItemPackagingId())
                .packagingCode(source.getPackagingCode())
                .packagingBarcode(source.getPackagingBarcode())
                .packagingSelectionSource(source.getPackagingSelectionSource())
                .unitCost(source.getUnitCost())
                .totalAmount(source.getTotalAmount())
                .costVarianceAmount(source.getCostVarianceAmount())
                .adjustDiffAmount(source.getAdjustDiffAmount())
                .state(source.getState())
                .description(source.getDescription())
                .createBy(source.getCreateBy())
                .updateBy(source.getUpdateBy())
                .createDate(source.getCreateDate())
                .modifiedDate(source.getModifiedDate())
                .lotInfo(source.getLotInfo())
                .exchanges(source.getExchanges())
                .infoExchanges(source.getInfoExchanges())
                .isDiscountItem(source.getIsDiscountItem())
                .build();
    }
}
