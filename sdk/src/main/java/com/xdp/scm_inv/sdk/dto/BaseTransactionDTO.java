package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
@Schema(description = "Thông tin chung của dòng hàng kho. Trong cùng phiếu, hàng/nhà máy/kho/vị trí phải duy nhất; "
        + "đơn vị, số lượng, lô và tham chiếu không làm tách khóa trùng.")
// Thong tin giao dich
public class BaseTransactionDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh giao dịch")
    Long id;

    @Schema(description = "Khóa tương quan của dòng đầu vào để nhận lỗi, kể cả dòng mới chưa có ID DB.", example = "-1")
    Long checkId;

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã hàng hóa. Backend resolve sang hàng của công ty hiện tại trước khi kiểm trùng.",
            example = "ITEM-001")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Loại vật tư / hàng hóa")
    String itemType;

    @Schema(description = "Đơn vị tính cơ sở")
    String unitBase;

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Tên kho hàng")
    String warehouseName;

    @Schema(description = "ID vị trí chính thức. Trống hoặc 0 là cấp kho; mỗi vị trí thực là một khóa riêng. "
            + "Cùng hàng/site/kho/vị trí bị chặn dù chọn lô khác.", nullable = true)
    Long locationId;

    @Schema(description = "Mã vị trí chính thức trong đúng kho; được resolve từ snapshot cùng ID khi kiểm trùng.",
            example = "LOC-01", nullable = true)
    String locationCode;

    @Schema(description = "Tên vị trí kho")
    String locationName;

    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã lô đã chọn. Khác lô không cho phép thêm dòng hàng thứ hai trong cùng site/kho/vị trí.")
    String lotCode;

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Số lượng quy đổi theo đơn vị tính cơ sở")
    BigDecimal baseQuantity;

    @Schema(description = "Tỷ lệ quy đổi đơn vị tính")
    BigDecimal rate;

    @Schema(description = "ID phiếu giao dịch")
    Long headerId;

    @Schema(description = "Mã phiếu giao dịch")
    String headerCode;

    @Schema(description = "Mã phiếu tham chiếu. Với điều chỉnh kiểm kê: mã phiếu kiểm kê đã duyệt của dòng này; mỗi dòng có thể chọn phiếu khác nhau.")
    String refHeaderCode;

    @Schema(description = "Mã đối tượng tham chiếu. Với điều chỉnh kiểm kê, backend ghi mã phiếu kiểm kê theo refHeaderCode.")
    String refCode;

    @Schema(description = "ID đối tượng tham chiếu. Với refType=AUDIT: ID dòng inv_audit_detail, không phải ID đầu phiếu kiểm kê.")
    Long refId;

    @Schema(description = "ID lượt lấy hàng của dòng GI; backend kiểm tra và lưu từ dòng tham chiếu, null khi không qua Picking")
    Long pickingExecutionId;

    @Schema(description = "Loại đối tượng tham chiếu (SOURCE/TARGET...). Với điều chỉnh kiểm kê type=AUDIT, từng dòng phải truyền AUDIT cùng refHeaderCode và refId.")
    String refType;

    @Schema(description = "Tài khoản Nợ")
    String debit;

    @Schema(description = "Tài khoản Có")
    String credit;

    @Schema(description = "ID hệ thống tài khoản (COA)")
    Long coaId;

    @Schema(description = "ID sổ cái kế toán (SOB)")
    Long sobId;

    @Builder.Default
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Dữ liệu bổ sung dạng Map JSON")
    Map<String, Object> data = new HashMap<>();

    @Builder.Default
    @Schema(description = "Danh sách thông tin trao đổi")
    List<InfoExchangeDTO> infoExchanges = new ArrayList<>();

}
