package com.xdp.inv.migrate.dto.inventory;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;
import java.math.BigDecimal;

@Schema(description = "Kết quả check/ghi: có scope thực tế, chênh lệch theo bảng và digest để xác nhận lần ghi")
public record InventoryRevalueResult(
        @Schema(description = "CHECKED hoặc APPLIED; kiểm tra không ghi dữ liệu") String status,
        @Schema(description = "Mô tả kết quả và hướng xử lý bằng ngôn ngữ người dùng") String message,
        @Schema(description = "Company được kiểm/ghi; không nhận scope của tenant khác") long companyId,
        @Schema(description = "Phiên bản thuật toán dùng để dựng lại lịch sử") String engineVersion,
        @Schema(description = "Có thể apply với cùng nguồn/digest; không bỏ qua validate khi apply") boolean readyToApply,
        @Schema(description = "Digest nguồn + input; apply truyền lại vào expectedPlanDigest") String planDigest,
        @Schema(description = "COMPANY hoặc SITE") String pricingScope,
        @Schema(description = "Ngày nghiệp vụ đầu chuỗi đã đọc để chứng minh opening; có thể sớm hơn root") String replayFrom,
        @Schema(description = "Các phiếu gốc, ID/version đầu phiếu và dòng nhận từ check") List<Map<String, Object>> roots,
        @Schema(description = "Các hàng được mở rộng toàn kỳ/mọi kho và site") List<Long> itemIds,
        @Schema(description = "Tổng movement đã replay; transfer tính đủ hai vế") int movements,
        @Schema(description = "Số row thực sự thay đổi theo bảng; cột phi tiền giữ nguyên") Map<String, Long> changedRows,
        @Schema(description = "Tối đa 300 row before/after trong response; tổng vẫn đầy đủ") List<Difference> differences,
        @Schema(description = "true khi chi tiết đã đạt trần; audit apply giữ đầy đủ") boolean truncated,
        @Schema(description = "Giá trị cuối theo sổ WAC site và lớp lô; siteMinusLayerValue giải thích chênh basis, không ép các sổ bằng nhau")
        Map<String, BigDecimal> valuationBridge,
        @Schema(description = "Nguồn PO/MRP của root: dùng giá snapshot Kho kể cả 0; sửa trực tiếp chỉ ghi nhận chờ đối soát, không cập nhật ngược nguồn")
        List<SourceReconciliation> externalSourceReconciliations,
        @Schema(description = "DEFERRED: chưa phát hoặc sửa journal GL") String glStatus) {

    @Schema(description = "Trạng thái đối soát nguồn giá liên service; được lưu cùng kết quả audit khi apply")
    public record SourceReconciliation(
            @Schema(description = "Mã phiếu Kho được chọn") String code,
            @Schema(description = "Dòng giá Kho được chọn") long transactionId,
            @Schema(description = "PO hoặc MRP") String source,
            @Schema(description = "PENDING_SOURCE_RECONCILIATION khi sửa trực tiếp; INVENTORY_SNAPSHOT_USED khi replay") String status,
            @Schema(description = "Hướng xử lý khi nguồn có giá mới hoặc đồng bộ giá trở lại") String message) { }

    @Schema(description = "Các field đổi của một row; audit giữ full before-image khi ghi thật")
    public record Difference(
            @Schema(description = "Tên bảng nguồn chuẩn") String table,
            @Schema(description = "ID giữ nguyên trước/sau") long rowId,
            @Schema(description = "Các giá trị cũ của đúng field bị thay đổi") Map<String, Object> before,
            @Schema(description = "Các giá trị mới đã tính và kiểm") Map<String, Object> after) { }
}
