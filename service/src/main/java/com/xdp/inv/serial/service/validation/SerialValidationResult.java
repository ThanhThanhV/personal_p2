package com.xdp.inv.serial.service.validation;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Anh chup doi soat serial cua mot chung tu tai thoi diem goi API.
 * Ket qua chi phuc vu chan doan, khong sua hay tu dong bu du lieu.
 */
@Schema(name = "SerialValidationResult", description = "Ảnh chụp read-only dùng để đối soát serial của một chứng từ kho")
public record SerialValidationResult(
        @Schema(description = "ID đầu phiếu được đối soát", example = "677134909626880") Long headerId,
        @Schema(description = "Nghiệp vụ serial", allowableValues = {"GR", "GI", "TRANSFER"}, example = "TRANSFER") String operation,
        @Schema(description = "Trạng thái đầu phiếu tại thời điểm đối soát", example = "2") Integer headerStatus,
        @Schema(description = "Tổng số serial cần có theo quantity của các vật tư quản lý serial", example = "2") int expectedQuantity,
        @Schema(description = "Số history serial đang ở trạng thái DRAFT", example = "2") int draftHistoryQuantity,
        @Schema(description = "Số history serial đang ở trạng thái ACTIVE", example = "0") int activeHistoryQuantity,
        @Schema(description = "Số master serial ở trạng thái phù hợp với vòng đời chứng từ", example = "2") long masterQuantity,
        @Schema(description = "Số serial trong tập đối soát hiện còn tồn kho; chỉ mang tính tham khảo với phiếu đã duyệt", example = "2") int currentInventoryQuantity,
        @Schema(description = "Không phát hiện sai lệch theo các quy tắc đối soát được hỗ trợ", example = "true") boolean valid,
        @Schema(description = "Danh sách sai lệch; rỗng khi valid=true") List<Issue> issues
) {
    @Schema(name = "SerialValidationIssue", description = "Một sai lệch phát hiện khi đối soát serial")
    public record Issue(
            @Schema(description = "Mã message đa ngôn ngữ mô tả sai lệch", example = "serial.validate.snapshot.draft_history.mismatch") String messageKey,
            @Schema(description = "Số lượng mong đợi", example = "2") long expected,
            @Schema(description = "Số lượng thực tế", example = "1") long actual
    ) {
    }
}
