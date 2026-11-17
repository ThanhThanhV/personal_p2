package com.xdp.inv.dto.response;

import com.xdp.inv.model.ItemExchangeHistory;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(name = "ItemExchangeHistoryResponse", description = "Snapshot bất biến của một lần thay đổi cấu hình quy đổi")
@Deprecated(forRemoval = true)
public record ItemExchangeHistoryResponse(
        @Schema(description = "ID snapshot lịch sử", example = "99001") Long id,
        @Schema(description = "ID cấu hình quy đổi", example = "9001") Long itemExchangeId,
        @Schema(description = "ID hàng hóa", example = "101") Long itemId,
        @Schema(description = "Đơn vị nguồn", example = "BOX") String fromUnit,
        @Schema(description = "Đơn vị đích", example = "EA") String toUnit,
        @Schema(description = "Tỷ lệ tại thời điểm snapshot", example = "10") BigDecimal rate,
        @Schema(description = "Cờ chỉ cho phép số lượng nguyên tại thời điểm snapshot", example = "false") Boolean wholeQuantityOnly,
        @Schema(description = "Trạng thái khóa tại thời điểm snapshot", example = "false") Boolean lock,
        @Schema(description = "Nguồn tạo thay đổi", example = "UI_API") String changeSource,
        @Schema(description = "DELETE: xóa vật lý; SNAPSHOT: bản ghi cấu hình, bao gồm bật/tắt và lịch sử cũ",
                example = "DELETE") String action,
        @Schema(description = "Trạng thái cấu hình", example = "1") Integer status,
        @Schema(description = "Người thực hiện lấy từ audit chung", example = "admin") String createBy,
        @Schema(description = "Thời điểm ghi snapshot", example = "2026-09-18T08:30:00Z") Instant createDate,
        @Schema(description = "Version audit của snapshot", example = "0") Long version
) {
    public static ItemExchangeHistoryResponse of(ItemExchangeHistory history) {
        return new ItemExchangeHistoryResponse(
                history.getId(),
                history.getItemExchangeId(),
                history.getItemId(),
                history.getFromUnit(),
                history.getToUnit(),
                history.getRate(),
                history.getWholeQuantityOnly(),
                history.getLock(),
                history.getChangeSource(),
                history.getAction(),
                history.getStatus(),
                history.getCreateBy(),
                history.getCreateDate(),
                history.getVersion());
    }
}
