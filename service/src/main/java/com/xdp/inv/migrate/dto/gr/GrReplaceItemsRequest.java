package com.xdp.inv.migrate.dto.gr;

import com.xdp.inv.migrate.dto.common.MigrationDocumentRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.List;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Đổi hàng trên GR đã duyệt; giữ ngày, lượng, đơn vị nhập và tổng tiền. Chạy check=true trước.")
public class GrReplaceItemsRequest extends MigrationDocumentRequest {
    @Builder.Default
    @Schema(description = "Chạy thử đầy đủ rồi hoàn tác mọi dữ liệu thử", defaultValue = "true")
    private Boolean check = true;

    @Schema(description = "Version đầu phiếu nhận từ check; bắt buộc khi check=false")
    private Long expectedVersion;

    @Schema(description = "Lý do đổi hàng, dùng để lưu vết trên giao dịch", requiredMode = Schema.RequiredMode.REQUIRED)
    private String reason;

    @Schema(description = "1–200 dòng; mã hàng cũ và mới được kiểm lại trên server",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private List<Row> items;

    public record Row(
            Long transactionId,
            String expectedItemCode,
            String newItemCode,
            Long expectedVersion,
            Instant manufacturedAt,
            Instant expiredAt
    ) {
    }
}
