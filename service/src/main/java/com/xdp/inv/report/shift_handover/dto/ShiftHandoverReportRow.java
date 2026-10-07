package com.xdp.inv.report.shift_handover.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.math.BigDecimal;

import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

// Mỗi dòng là một bản ghi nguồn, phân biệt phiếu, transaction, lô, kho/vị trí và tham chiếu kiểm kê/LSX.
// Ví dụ hai bản ghi cùng lô tăng 2 cái/28 đồng và 3 cái/42 đồng vẫn trả hai dòng; tổng 5 cái/70 đồng.
@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
// Bảng báo cáo luôn có đủ cột, kể cả giao dịch cấp kho thiếu vị trí hoặc thiếu mã phiếu nguồn.
@JsonInclude(JsonInclude.Include.ALWAYS)
@Schema(description = "Một dòng bàn giao ca; dữ liệu thiếu danh mục không bị bỏ; lượng/tiền có dấu")
public class ShiftHandoverReportRow {
    @Schema(description = "Khóa dòng gồm bảng nguồn:ID; ổn định khi lọc/sort/phân trang", example = "LOT_TRANSACTION:123")
    private String rowKey;

    @Schema(description = "ID lot_transaction của dòng; null khi dùng transaction fallback hoặc history")
    private Long lotTransactionId;

    @Schema(description = "ID lot_history của thao tác tách/gộp; nghiệp vụ khác null")
    private Long lotHistoryId;

    @Schema(description = "Số thứ tự trong toàn tập sau lọc/sort")
    private Long no;

    @Schema(description = "ID bản ghi nguồn; dùng rowKey để định danh duy nhất trong báo cáo")
    private Long movementId;

    @Schema(description = "Nhóm nguồn TRANSACTION/TRANSFER/LOT_HISTORY; rowKey chỉ rõ bảng nguồn thực tế")
    private String movementSource;

    @Schema(description = "ID phiếu kho")
    private Long headerId;

    @Schema(description = "Mã phiếu kho inv_header.code, đi cùng headerId", example = "ADJ-IN_20261006_00004")
    private String headerCode;

    @Schema(description = "ID dòng giao dịch; có thể null khi lịch sử tách/gộp không liên kết dòng giao dịch")
    private Long invTransactionId;

    @Schema(description = "Mã dòng inv_transaction.code; khác headerCode/transactionCode là mã phiếu kho")
    private String invTransactionCode;

    @Schema(description = "ID nhà máy")
    private Long siteId;

    @Schema(description = "Mã nhà máy")
    private String siteCode;

    @Schema(description = "Tên nhà máy, thiếu danh mục vẫn giữ dòng")
    private String siteName;

    @Schema(description = "ID kho")
    private Long warehouseId;

    @Schema(description = "Mã kho")
    private String warehouseCode;

    @Schema(description = "Tên kho")
    private String warehouse;

    @Schema(description = "ID vị trí; null là giao dịch cấp kho vẫn được trả")
    private Long locationId;

    @Schema(description = "Mã vị trí")
    private String locationCode;

    @Schema(description = "Tên vị trí")
    private String locationName;

    @Schema(description = "Đường dẫn tên vị trí hiện tại")
    private String locationPath;

    @Schema(description = "Tên Zone theo cây vị trí cùng tenant và kho")
    private String zone;

    @Schema(description = "Tên Rack theo cây vị trí")
    private String rack;

    @Schema(description = "Tên Cell/Bin theo cây vị trí")
    private String cell;

    @Schema(description = "ID khu vực; null khi giao dịch không có cấp này")
    private Long zoneId;

    @Schema(description = "Mã khu vực; null khi giao dịch không có cấp này")
    private String zoneCode;

    @Schema(description = "Tên khu vực; null khi giao dịch không có cấp này")
    private String zoneName;

    @Schema(description = "ID kệ; null khi giao dịch không có cấp này")
    private Long rackId;

    @Schema(description = "Mã kệ; null khi giao dịch không có cấp này")
    private String rackCode;

    @Schema(description = "Tên kệ; null khi giao dịch không có cấp này")
    private String rackName;

    @Schema(description = "ID hàng vị trí; null khi giao dịch không có cấp này")
    private Long rowId;

    @Schema(description = "Mã hàng vị trí; null khi giao dịch không có cấp này")
    private String rowCode;

    @Schema(description = "Tên hàng vị trí; null khi giao dịch không có cấp này")
    private String rowName;

    @Schema(description = "ID ô/hàng vị trí; cùng cấp ROW/CELL/BIN, cùng giá trị rowId")
    private Long cellId;

    @Schema(description = "Mã ô/hàng vị trí; cùng giá trị rowCode")
    private String cellCode;

    @Schema(description = "Tên ô/hàng vị trí; cùng giá trị rowName")
    private String cellName;

    @Schema(description = "Tên kho, cùng giá trị warehouse; dùng cho cột mã/tên kho")
    private String warehouseName;

    @Schema(description = "Trạng thái chứng từ: 1 = đã duyệt; báo cáo chỉ lấy phát sinh đã ghi sổ")
    private Integer status;

    @Schema(description = "ID người tạo phiếu; tách/gộp lấy người thực hiện history, dùng để lọc/định danh")
    private String createBy;

    @Schema(description = "Họ tên người tạo; thiếu dịch vụ user dùng lại ID")
    private String creatorName;

    @Schema(description = "ID hàng")
    private Long itemId;

    @Schema(description = "Mã hàng")
    private String itemCode;

    @Schema(description = "Tên hàng")
    private String itemName;

    @Schema(description = "Đơn vị lượng lấy từ nguồn movement; không tự đổi sang Item.unit")
    private String unit;

    @Schema(description = "Tên đơn vị; thiếu danh mục dùng mã unit")
    private String unitName;

    @Schema(description = "Số chứng từ")
    private String documentNumber;

    @Schema(description = "Mã phiếu kho, cùng giá trị headerCode")
    private String transactionCode;

    @Schema(description = "GR/GI/ADJ-IN/ADJ-OUT/TRANSFER/SPLIT/MERGE")
    private String transaction;

    @Schema(description = "Tên loại nghiệp vụ phát sinh")
    private String transactionType;

    @Schema(description = "INCREASE/DECREASE; chuyển kho có hai phía, hủy đảo chiều")
    private String direction;

    @Schema(description = "Thời điểm giao dịch; tách/gộp dùng createDate history, fallback transDate")
    private Instant transDate;

    @Schema(description = "ID lô; null vẫn giữ dòng")
    private Long lotId;

    @Schema(description = "Mã lô")
    private String lotCode;

    @Schema(description = "Ghi chú dòng, fallback ghi chú phiếu")
    private String description;

    @Schema(description = "Lượng có dấu: tăng dương, giảm âm; lượng của một movement nguồn")
    private BigDecimal totalQuantity;

    @Schema(description = "Đơn giá dòng = tiền dòng/lượng dòng; lượng 0 trả null")
    private BigDecimal totalUnitCost;

    @Schema(description = "Thành tiền biến động có dấu; ADJ giữ tổng transaction bằng phân bổ lượng")
    private BigDecimal totalAmount;

    @Schema(description = "Tiền định giá biến động; xuất STANDARD/MANUAL dùng snapshot chuẩn/giá gốc")
    private BigDecimal inventoryAmount;

    @Schema(description = "Chênh = totalAmount - inventoryAmount; không cộng thêm vào totalAmount")
    private BigDecimal costVarianceAmount;

    @Schema(description = "Số bản ghi nguồn của dòng; luôn 1 trong báo cáo chi tiết")
    private Long movementCount;

    @Schema(description = "Phiếu gốc đã bị hủy; vẫn giữ khi xem ca lịch sử")
    private Boolean canceled;

    @Schema(description = "Đây là phiếu đảo DOCUMENT-CANCEL")
    private Boolean cancellationDocument;

    @Schema(description = "DIRECT/AUDIT/INVOICE của header ADJ, nghiệp vụ khác null")
    private String adjustmentType;

    @Schema(description = "Loại nguồn từng dòng, fallback header")
    private String refType;

    @Schema(description = "Mã dòng nguồn; có thể null với kiểm kê")
    private String refCode;

    @Schema(description = "Mã phiếu nguồn; kiểm kê lấy tham chiếu trên dòng giao dịch, nếu thiếu lấy tham chiếu phiếu AUDIT trên phiếu kho")
    private String refHeaderCode;

    @Schema(description = "ID dòng nguồn, ví dụ inv_audit_detail.id")
    private Long refId;

    @Schema(description = "ID lệnh sản xuất liên quan dòng giao dịch")
    private Long prdOrdId;

    @Schema(description = "Mã LSX snapshot trên dòng")
    private String prdOrdCode;

    @Schema(description = "Thiếu danh mục hàng/site/kho/vị trí/lô liên quan; giữ dòng để đối soát")
    private Boolean missingMasterData;

}
