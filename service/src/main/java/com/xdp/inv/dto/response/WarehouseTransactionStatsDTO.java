package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * DTO for warehouse transaction statistics data
 * Contains only necessary information for statistics calculation
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class WarehouseTransactionStatsDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "ID tham chiếu")
    Long refId;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Inv đầu phiếu")
    Long invHeader;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "ID nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "ID kho hàng")
    String warehouseCode;

    // Ma cua Vi tri trong Kho
    @Schema(description = "Location mã")
    String locationCode;

    // Loai cua Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    @Schema(description = "Trạng thái xử lý")
    String state;

    // From InvHeader
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

    @Schema(description = "Mã nghiệp vụ giao dịch")
    String transaction;

    @Schema(description = "Mã loại giao dịch")
    String transCode;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "Người tạo bản ghi")
    String createBy;

    @Schema(description = "Người cập nhật bản ghi")
    String updateBy;

}
