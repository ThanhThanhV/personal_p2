package com.xdp.inv.report.support.purchase_transaction.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc dữ liệu thô support báo cáo PO; không nhận supplier/PO vì thuộc service mua hàng")
public class PurchaseMovementRequest {

    @NotNull(message = "{support.purchase_movement.date_required}")
    @Schema(
            description = "Từ ngày chứng từ, bao gồm mốc này; bắt buộc offset/timezone",
            requiredMode = Schema.RequiredMode.REQUIRED,
            example = "2026-10-01T00:00:00+07:00"
    )
    private Instant fromDate;

    @NotNull(message = "{support.purchase_movement.date_required}")
    @Schema(
            description = "Đến ngày chứng từ, bao gồm mốc này; không tự kéo dài hết ngày",
            requiredMode = Schema.RequiredMode.REQUIRED,
            example = "2026-10-31T23:59:59.999999+07:00"
    )
    private Instant toDate;

    @ArraySchema(arraySchema = @Schema(description = "Để trống lấy GR mua, điều chỉnh và hai vế điều chuyển liên quan; TRN legacy trả TRANSFER",
            example = "[\"GR\",\"ADJ-IN\",\"ADJ-OUT\",\"TRANSFER\"]"),
            schema = @Schema(type = "string", allowableValues = {"GR", "ADJ-IN", "ADJ-OUT", "TRANSFER"}))
    private List<String> transactions;

    @Schema(description = "Danh sách mã hàng chính xác; rỗng không giới hạn", example = "[\"SPN001\"]")
    private List<String> itemCodes;

    @Schema(description = "Từ khóa chứa trong mã hoặc tên hàng, không phân biệt hoa thường", example = "Hạt nhựa")
    private String itemKeyword;
}
