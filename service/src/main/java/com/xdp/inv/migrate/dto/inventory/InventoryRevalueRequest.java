package com.xdp.inv.migrate.dto.inventory;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** Lệnh kiểm tra/định giá lại; không cho client sửa lượng hoặc phân bổ vật lý. */
@Data
@Schema(description = "Định giá lại toàn chuỗi từ chứng từ đã ghi sổ, kể cả chứng từ backdate")
public class InventoryRevalueRequest {

    @Schema(description = "Khóa migration theo chính sách hiện hành; không ghi vào audit", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String key;

    @Schema(description = "Mặc định true: tính và thử SQL trong savepoint rồi rollback, không commit dữ liệu", defaultValue = "true")
    private Boolean check = true;

    @Schema(description = "Lý do sửa giá/đối soát, bắt buộc cả check/apply", example = "Sửa đơn giá nhập sai theo biên bản đối soát")
    private String reason;

    @Schema(description = "Mã yêu cầu duy nhất trong công ty; retry cùng nội dung không ghi lần hai", example = "price-correction-20261030-01")
    private String requestId;

    @Schema(description = "Digest của lần check gần nhất; bắt buộc khi check=false")
    private String expectedPlanDigest;

    @Schema(description = "Tối đa 20 phiếu, tổng 200 dòng được chọn; hệ thống tự mở rộng toàn lịch sử hàng liên quan")
    private List<Document> documents;

    @JsonAnySetter
    public void rejectUnknown(String field, Object ignored) {
        throw new IllegalArgumentException("Trường không được hỗ trợ trong lệnh sửa giá: " + field);
    }

    @Data
    @Schema(description = "Phiếu đầu, giữa hoặc cuối chuỗi cần sửa input giá hoặc tính lại giá dẫn xuất")
    public static class Document {

        @Schema(description = "Mã phiếu thuộc đúng công ty, đã posted", example = "GR-EXAMPLE")
        private String code;

        @Schema(description = "CORRECT_SOURCE_COST sửa input giá độc lập; REPLAY_DERIVED_COST tính lại từ nguồn, không nhận giá tay",
                allowableValues = {"CORRECT_SOURCE_COST", "REPLAY_DERIVED_COST"})
        private String action;

        @Schema(description = "Version đầu phiếu nhận từ check; bắt buộc khi ghi")
        private Long expectedVersion;

        @Schema(description = "Các dòng cần xử lý; mọi downstream của các hàng này được tính cùng một kế hoạch")
        private List<Line> items;

        @JsonAnySetter
        public void rejectUnknown(String field, Object ignored) {
            throw new IllegalArgumentException("Không cho phép thay trường phiếu qua lệnh sửa giá: " + field);
        }
    }

    @Data
    @Schema(description = "Dòng gốc và giá đã đối soát; lượng/ngày/hàng/kho/lô giữ nguyên")
    public static class Line {

        @Schema(description = "ID inv_transaction trong đúng phiếu", example = "102")
        private Long transactionId;

        @Schema(description = "Version dòng nhận từ check; bắt buộc khi ghi")
        private Long expectedVersion;

        @Schema(description = "Giá cũ mong đợi; kiểm cùng version để tránh ghi đè dữ liệu mới")
        private BigDecimal expectedUnitCost;

        @Schema(description = "Giá mới theo đơn vị dòng, tối đa 6 số lẻ; giá nhập độc lập >=0 (kể cả PO/MRP), "
                + "giá xuất tay phải dương, NO_COST chỉ nhận 0")
        private BigDecimal newUnitCost;

        @JsonAnySetter
        public void rejectUnknown(String field, Object ignored) {
            throw new IllegalArgumentException("Không cho phép thay lượng/ngày/hàng/kho/lô qua lệnh sửa giá: " + field);
        }
    }
}
