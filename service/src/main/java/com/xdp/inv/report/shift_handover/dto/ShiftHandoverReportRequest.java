package com.xdp.inv.report.shift_handover.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.NotNull;

// Ca là khoảng fromDate <= thời điểm < toDate, không cần tạo bảng ca.
// Ví dụ ca 06:00–14:00: giao dịch đúng 14:00 thuộc ca 14:00–22:00, không lấy hai lần.
@Getter
@Setter
@Schema(description = "Bộ lọc bàn giao ca; thời gian bắt buộc, các danh sách rỗng là không lọc")
public class ShiftHandoverReportRequest {
    @NotNull
    @Schema(description = "Bắt đầu ca, bao gồm mốc này; bắt buộc có múi giờ", example = "2026-10-07T06:00:00+07:00")
    private Instant fromDate;

    @NotNull
    @Schema(description = "Kết thúc ca, không lấy đúng mốc này; ca sau bắt đầu từ đây", example = "2026-10-07T14:00:00+07:00")
    private Instant toDate;

    @Schema(description = "Mã nhà máy; bỏ trống không lọc")
    private List<String> siteCodes;

    @Schema(description = "Mã kho; bỏ trống không lọc")
    private List<String> warehouseCodes;

    @Schema(description = "Mã vị trí; bỏ trống không lọc")
    private List<String> locationCodes;

    @Schema(description = "Mã hàng; bỏ trống không lọc")
    private List<String> itemCodes;

    @Schema(description = "Mã lô; bỏ trống không lọc")
    private List<String> lotCodes;

    @Schema(description = "Nghiệp vụ GR/GI/ADJ-IN/ADJ-OUT/TRANSFER/SPLIT/MERGE; bỏ trống không lọc")
    private List<String> transactions;

    @Schema(description = "Nguồn điều chỉnh DIRECT/AUDIT/INVOICE; bỏ trống không lọc")
    private List<String> adjustmentTypes;

    @Schema(description = "Mã phiếu kho; bỏ trống không lọc")
    private List<String> transactionCodes;

    @Schema(description = "ID người tạo phiếu hoặc người thực hiện tách/gộp, không phải họ tên; bỏ trống không lọc")
    private List<String> creatorIds;

    @Schema(description = "Mã lệnh sản xuất trên dòng; bỏ trống không lọc")
    private List<String> prdOrdCodes;

    @Schema(description = "Mã phiếu nguồn trên dòng, ví dụ phiếu kiểm kê; bỏ trống không lọc")
    private List<String> refHeaderCodes;

    @Schema(description = "Đơn vị tính của lượng hiển thị; bỏ trống không lọc")
    private List<String> units;

    @Schema(description = "ID nhà máy tùy chọn, dùng cùng mã nếu truyền cả hai")
    private List<Long> siteIds;

    @Schema(description = "ID kho tùy chọn, dùng cùng mã nếu truyền cả hai")
    private List<Long> warehouseIds;

    @Schema(description = "ID vị trí tùy chọn, dùng cùng mã nếu truyền cả hai")
    private List<Long> locationIds;

    @Schema(description = "ID hàng tùy chọn, dùng cùng mã nếu truyền cả hai")
    private List<Long> itemIds;

    @Schema(description = "Danh sách ID khu vực; chọn nhiều, rỗng không lọc; lấy cả giao dịch ở cấp con")
    private List<Long> zoneIds;

    @Schema(description = "Danh sách mã khu vực; chọn nhiều, rỗng không lọc; lấy cả giao dịch ở cấp con")
    private List<String> zoneCodes;

    @Schema(description = "Danh sách ID kệ; chọn nhiều, rỗng không lọc; lấy cả giao dịch ở cấp con")
    private List<Long> rackIds;

    @Schema(description = "Danh sách mã kệ; chọn nhiều, rỗng không lọc; lấy cả giao dịch ở cấp con")
    private List<String> rackCodes;

    @Schema(description = "Danh sách ID hàng vị trí (không phải vật tư); chọn nhiều, rỗng không lọc; lấy cả giao dịch ở cấp con")
    private List<Long> rowIds;

    @Schema(description = "Danh sách mã hàng vị trí (không phải vật tư); chọn nhiều, rỗng không lọc; lấy cả giao dịch ở cấp con")
    private List<String> rowCodes;

    @Schema(description = "Danh sách ID ô/hàng vị trí (ROW/CELL/BIN); chọn nhiều, rỗng không lọc")
    private List<Long> cellIds;

    @Schema(description = "Danh sách mã ô/hàng vị trí (ROW/CELL/BIN); chọn nhiều, rỗng không lọc")
    private List<String> cellCodes;

    @Schema(description = "Trạng thái chứng từ; rỗng không lọc. Chỉ 1 (đã duyệt) có phát sinh trong báo cáo")
    private List<Integer> statuses;

    @Schema(description = "Cờ đã hủy của phiếu gốc; null lấy cả gốc và phiếu đảo")
    private Boolean canceled;

    @Schema(description = "Tìm gần đúng mã/tên hàng, kho, vị trí, phiếu, lô, LSX và mã tham chiếu")
    private String keyword;

}
