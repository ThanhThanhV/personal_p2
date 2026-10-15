package com.xdp.inv.migrate.dto.expiry;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** Một trang chuyển đổi HSD; caller giữ nguyên mốc trên khi tiếp tục các trang sau. */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Kiểm tra hoặc chuyển đổi một batch Item và GR cũ theo company từ header cid")
public class ExpiryCutoverRequest extends MigrationKeyRequest {

    @Schema(description = "Mặc định chỉ kiểm tra, không khóa/ghi dữ liệu", defaultValue = "true")
    private Boolean check = true;

    @Schema(description = "Bắt buộc true khi ghi: đã backup, dừng writer Item/GR/import/sync và drain consumer")
    private Boolean writesPausedConfirmed = false;

    @Schema(description = "ID Item cuối đã xử lý; bắt đầu 0", defaultValue = "0", minimum = "0")
    private Long itemAfterId = 0L;

    @Schema(description = "Mốc MAX(id) Item. Bỏ trống lần đầu để server lấy; giữ nguyên qua các batch")
    private Long itemThroughId;

    @Schema(description = "ID transaction cuối đã quét; bắt đầu 0", defaultValue = "0", minimum = "0")
    private Long transactionAfterId = 0L;

    @Schema(description = "Mốc MAX(id) transaction. Bỏ trống lần đầu để server lấy; giữ nguyên qua các batch")
    private Long transactionThroughId;

    @Schema(description = "Giới hạn riêng cho mỗi tập Item/transaction, không dùng OFFSET",
            defaultValue = "1000", minimum = "1", maximum = "5000")
    private Integer batchSize = 1000;

    @Schema(description = "Giới hạn ID lỗi/cảnh báo trả về; counters luôn tính toàn batch",
            defaultValue = "100", minimum = "1", maximum = "500")
    private Integer issueLimit = 100;
}
