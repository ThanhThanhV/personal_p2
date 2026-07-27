package com.xdp.inv.dto.response;

import com.xdp.inv.dto.projection.ItemLocationHistoryViewProjection;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Một dòng sổ chi tiết biến động tồn theo vị trí, kèm thông tin master, chứng từ kho và dòng giao dịch được join trực tiếp từ DB.")
public class ItemLocationHistoryViewDTO {

    @Schema(description = "ID lịch sử")
    Long id;

    @Schema(description = "ID dòng tồn item_location liên quan")
    Long itemLocationId;

    @Schema(description = "ID site")
    Long siteId;

    @Schema(description = "Mã site")
    String siteCode;

    @Schema(description = "Tên site")
    String siteName;

    @Schema(description = "ID kho")
    Long warehouseId;

    @Schema(description = "Mã kho")
    String warehouseCode;

    @Schema(description = "Tên kho")
    String warehouseName;

    @Schema(description = "ID vị trí phát sinh biến động")
    Long locationId;

    @Schema(description = "Mã vị trí")
    String locationCode;

    @Schema(description = "Tên vị trí")
    String locationName;

    @Schema(description = "Loại vị trí")
    String locationType;

    @Schema(description = "Đường dẫn mã vị trí")
    String locationPathCode;

    @Schema(description = "Đường dẫn tên vị trí")
    String locationPathName;

    @Schema(description = "ID vật tư")
    Long itemId;

    @Schema(description = "Mã vật tư")
    String itemCode;

    @Schema(description = "SKU vật tư")
    String itemSku;

    @Schema(description = "Tên vật tư")
    String itemName;

    @Schema(description = "ID lô")
    Long lotId;

    @Schema(description = "Mã lô")
    String lotCode;

    @Schema(description = "Ngày nhận lô")
    Instant lotReceiverDate;

    @Schema(description = "Ngày hết hạn lô")
    Instant lotExpiredDate;

    @Schema(description = "ID đầu phiếu kho")
    Long invHeaderId;

    @Schema(description = "Mã phiếu kho")
    String invHeaderCode;

    @Schema(description = "Số chứng từ")
    String documentNo;

    @Schema(description = "Nghiệp vụ đầu phiếu, ví dụ GR/GI/TRN")
    String headerTransaction;

    @Schema(description = "Mã loại giao dịch của đầu phiếu")
    String headerTransCode;

    @Schema(description = "Loại tham chiếu đầu phiếu")
    String headerRefType;

    @Schema(description = "Mã tham chiếu đầu phiếu")
    String headerRefCode;

    @Schema(description = "Trạng thái đầu phiếu")
    Integer headerStatus;

    @Schema(description = "ID dòng giao dịch kho")
    Long invTransactionId;

    @Schema(description = "Mã dòng giao dịch kho")
    String invTransactionCode;

    @Schema(description = "Mã tham chiếu của dòng giao dịch")
    String invTransactionRefCode;

    @Schema(description = "Mã đầu tham chiếu của dòng giao dịch")
    String invTransactionRefHeaderCode;

    @Schema(description = "ID giao dịch lô/vị trí")
    Long lotTransactionId;

    @Schema(description = "Mã tham chiếu giao dịch lô")
    String lotTransactionRefCode;

    @Schema(description = "Loại tham chiếu giao dịch lô")
    String lotTransactionRefType;

    @Schema(description = "Nghiệp vụ giao dịch lô")
    String lotTransactionAction;

    @Schema(description = "Loại giao dịch đã ghi vào lịch sử")
    String transType;

    @Schema(description = "Đơn vị tính")
    String unit;

    @Schema(description = "Thời điểm biến động")
    Instant transDate;

    @Schema(description = "Số lượng biến động luôn ở dạng trị tuyệt đối")
    BigDecimal quantity;

    @Schema(description = "Số lượng có dấu: âm với DECREASE, dương với INCREASE")
    BigDecimal signedQuantity;

    @Schema(description = "Tồn vật lý sau biến động")
    BigDecimal onHand;

    @Schema(description = "Số lượng giữ sau biến động")
    BigDecimal allocated;

    @Schema(description = "Số lượng khả dụng sau biến động")
    BigDecimal available;

    @Schema(description = "Chiều biến động: INCREASE hoặc DECREASE")
    String command;

    @Schema(description = "Nghiệp vụ gây biến động, ví dụ PUT_AWAY/PICKING/TRANSFER")
    String action;

    @Schema(description = "Mã đầu tham chiếu do nghiệp vụ ghi nhận")
    String refHeaderCode;

    @Schema(description = "ID đối tượng tham chiếu do nghiệp vụ ghi nhận")
    Long refId;

    @Schema(description = "Bản ghi có thuộc giao dịch đã hủy hay không")
    Boolean cancelled;

    @Schema(description = "Trạng thái entity")
    Integer status;

    @Schema(description = "Thời điểm tạo lịch sử")
    Instant createDate;

    @Schema(description = "Thời điểm sửa lịch sử gần nhất")
    Instant modifiedDate;

    public static ItemLocationHistoryViewDTO from(ItemLocationHistoryViewProjection row) {
        return ItemLocationHistoryViewDTO.builder()
                .id(row.getId())
                .itemLocationId(row.getItemLocationId())

                .siteId(row.getSiteId())
                .siteCode(row.getSiteCode())
                .siteName(row.getSiteName())

                .warehouseId(row.getWarehouseId())
                .warehouseCode(row.getWarehouseCode())
                .warehouseName(row.getWarehouseName())

                .locationId(row.getLocationId())
                .locationCode(row.getLocationCode())
                .locationName(row.getLocationName())
                .locationType(row.getLocationType())
                .locationPathCode(row.getLocationPathCode())
                .locationPathName(row.getLocationPathName())

                .itemId(row.getItemId())
                .itemCode(row.getItemCode())
                .itemSku(row.getItemSku())
                .itemName(row.getItemName())

                .lotId(row.getLotId())
                .lotCode(row.getLotCode())
                .lotReceiverDate(row.getLotReceiverDate())
                .lotExpiredDate(row.getLotExpiredDate())

                .invHeaderId(row.getInvHeaderId())
                .invHeaderCode(row.getInvHeaderCode())
                .documentNo(row.getDocumentNo())
                .headerTransaction(row.getHeaderTransaction())
                .headerTransCode(row.getHeaderTransCode())
                .headerRefType(row.getHeaderRefType())
                .headerRefCode(row.getHeaderRefCode())
                .headerStatus(row.getHeaderStatus())

                .invTransactionId(row.getInvTransactionId())
                .invTransactionCode(row.getInvTransactionCode())
                .invTransactionRefCode(row.getInvTransactionRefCode())
                .invTransactionRefHeaderCode(row.getInvTransactionRefHeaderCode())

                .lotTransactionId(row.getLotTransactionId())
                .lotTransactionRefCode(row.getLotTransactionRefCode())
                .lotTransactionRefType(row.getLotTransactionRefType())
                .lotTransactionAction(row.getLotTransactionAction())

                .transType(row.getTransType())
                .unit(row.getUnit())
                .transDate(row.getTransDate())
                .quantity(row.getQuantity())
                .signedQuantity(row.getSignedQuantity())

                .onHand(row.getOnHand())
                .allocated(row.getAllocated())
                .available(row.getAvailable())

                .command(row.getCommand())
                .action(row.getAction())
                .refHeaderCode(row.getRefHeaderCode())
                .refId(row.getRefId())
                .cancelled(row.getCancelled())

                .status(row.getStatus())
                .createDate(row.getCreateDate())
                .modifiedDate(row.getModifiedDate())
                .build();
    }
}
