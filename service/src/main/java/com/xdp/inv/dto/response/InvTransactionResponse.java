package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvTransaction;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
@Schema(
        name = "InvTransactionResponse",
        description = "Chi tiết một giao dịch kho, gồm nguồn/đích điều chuyển, hạch toán và các lớp lô liên quan"
)
public class InvTransactionResponse {

    @Schema(description = "Số lượng nhập hàng tại lần nhận GR này, theo đơn vị dòng Kho")
    BigDecimal receiptOrderQuantity;

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "Lượt lấy hàng được chọn cho dòng GI; null khi không qua Picking hoặc dữ liệu cũ chưa lưu lựa chọn")
    Long pickingExecutionId;

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Phương pháp tính giá được snapshot tại thời điểm tạo giao dịch")
    String pricingMethod;

    @Schema(description = "Internal site or branch ID of the inventory transaction")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Internal warehouse ID of the inventory transaction")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Internal warehouse-location ID; null when the transaction is recorded directly at warehouse level")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    @Schema(description = "ID nhà máy / chi nhánh đích; chỉ có trên giao dịch điều chuyển")
    Long toSiteId;

    @Schema(description = "Mã nhà máy / chi nhánh đích; chỉ có trên giao dịch điều chuyển")
    String toSiteCode;

    @Schema(description = "ID kho đích; chỉ có trên giao dịch điều chuyển")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích; chỉ có trên giao dịch điều chuyển")
    String toWarehouseCode;

    @Schema(description = "ID vị trí kho đích; null khi điều chuyển ở cấp kho")
    Long toLocationId;

    @Schema(description = "Mã vị trí kho đích; trả mã kho khi site không quản lý vị trí")
    String toLocationCode;

    // Duong dan cua Vi tri trong Kho
    @Schema(description = "Đường dẫn vị trí kho")
    String locationPath;

    // Loai cua Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    // Total amount = unitCost * quantity
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    //state
    @Schema(description = "Trạng thái xử lý")
    String state;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày cập nhật bản ghi")
    Instant modifiedDate;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "Người tạo bản ghi")
    String createBy;

    @Schema(description = "Người cập nhật bản ghi")
    String updateBy;

    @Schema(description = "Các dòng hạch toán của giao dịch; Transfer V2 có đúng một dòng Nợ và một dòng Có")
    List<InvAccounting> account;

    @Schema(description = "Các lớp lô được phân bổ cho giao dịch; một giao dịch Transfer V2 có thể dùng nhiều lô nguồn")
    List<PickItem> lot;

    public static InvTransactionResponse of(
            InvTransaction invTransaction,
            String itemCode,
            String siteCode,
            String warehouseCode,
            String locationCode,
            List<InvAccounting> accounts,
            List<PickItem> items
    ) {
        return InvTransactionResponse.builder()
                .id(invTransaction.getId())
                .code(invTransaction.getCode())
                .invHeaderId(invTransaction.getInvHeaderId())
                .pickingExecutionId(invTransaction.getPickingExecutionId())
                .itemId(invTransaction.getItemId())
                .itemCode(itemCode)
                .pricingMethod(invTransaction.getPricingMethod())
                .siteId(invTransaction.getSiteId())
                .siteCode(siteCode)
                .warehouseId(invTransaction.getWarehouseId())
                .warehouseCode(warehouseCode)
                .locationId(invTransaction.getLocationId())
                .locationCode(locationCode)
                .toSiteId(invTransaction.getToSiteId())
                .toWarehouseId(invTransaction.getToWarehouseId())
                .toLocationId(invTransaction.getToLocationId())
                .locationPath(invTransaction.getLocationPath())
                .locationType(invTransaction.getLocationType())
                .quantity(invTransaction.getQuantity())
                .receiptOrderQuantity(invTransaction.getReceiptOrderQuantity())
                .unit(invTransaction.getUnit())
                .unitCost(invTransaction.getUnitCost())
                .totalAmount(invTransaction.getTotalAmount())
                .state(invTransaction.getState())
                .createDate(invTransaction.getCreateDate())
                .modifiedDate(invTransaction.getModifiedDate())
                .status(invTransaction.getStatus())
                .companyId(invTransaction.getCompanyId())
                .createBy(invTransaction.getCreateBy())
                .updateBy(invTransaction.getUpdateBy())
                .account(accounts)
                .lot(items)
                .build();
    }

}
