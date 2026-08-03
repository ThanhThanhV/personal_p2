package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.Set;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Điều kiện tra cứu sổ chi tiết biến động tồn theo vị trí. Các danh sách rỗng hoặc null được hiểu là không lọc.")
public class ItemLocationHistorySearch {

    @Schema(description = "Từ khóa tìm trên mã/tên vật tư, site, kho, vị trí, lô, chứng từ và tham chiếu", example = "GI-2026")
    String keyword;

    @Schema(description = "Danh sách ID lịch sử item_location_history")
    Set<Long> ids;

    @Schema(description = "Danh sách ID dòng tồn vị trí; dùng để mở lịch sử từ một dòng item_location")
    Set<Long> itemLocationIds;

    @Schema(description = "Danh sách ID site")
    Set<Long> siteIds;

    @Schema(description = "Danh sách ID kho")
    Set<Long> warehouseIds;

    @Schema(description = "Danh sách ID vị trí")
    Set<Long> locationIds;

    @Schema(description = "Danh sách ID vật tư")
    Set<Long> itemIds;

    @Schema(description = "Danh sách ID lô")
    Set<Long> lotIds;

    @Schema(description = "Danh sách ID đầu phiếu kho InvHeader")
    Set<Long> invHeaderIds;

    @Schema(description = "Danh sách ID dòng giao dịch InvTransaction")
    Set<Long> invTransactionIds;

    @Schema(description = "Danh sách mã site")
    Set<String> siteCodes;

    @Schema(description = "Danh sách mã kho")
    Set<String> warehouseCodes;

    @Schema(description = "Danh sách mã vị trí")
    Set<String> locationCodes;

    @Schema(description = "Danh sách mã vật tư")
    Set<String> itemCodes;

    @Schema(description = "Danh sách mã lô")
    Set<String> lotCodes;

    @Schema(description = "Danh sách loại giao dịch", example = "[\"GR\",\"GI\",\"TRN\"]")
    Set<String> transTypes;

    @Schema(description = "Chiều biến động", example = "[\"INCREASE\",\"DECREASE\"]")
    Set<String> commands;

    @Schema(description = "Nghiệp vụ tạo biến động", example = "[\"PUT_AWAY\",\"PICKING\",\"TRANSFER\"]")
    Set<String> actions;

    @Schema(description = "Thời điểm giao dịch từ, bao gồm giá trị này", example = "2026-01-01T00:00:00Z")
    Instant transDateFrom;

    @Schema(description = "Thời điểm giao dịch đến, bao gồm giá trị này", example = "2026-12-31T23:59:59Z")
    Instant transDateTo;

    @Schema(description = "Lọc bản ghi lịch sử đã bị đánh dấu hủy; null là lấy cả hai")
    Boolean cancelled;

    @Schema(description = "Danh sách trạng thái entity", example = "[1]")
    Set<Integer> statuses;
}
