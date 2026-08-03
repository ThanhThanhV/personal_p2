package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.util.Set;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Điều kiện tra cứu tồn kho vật lý theo vị trí. Các danh sách rỗng hoặc null được hiểu là không lọc.")
public class ItemLocationSearch {

    @Schema(description = "Từ khóa tìm gần đúng trên mã/tên site, kho, vị trí, vật tư và mã lô", example = "BIN-A01")
    String keyword;

    @Schema(description = "Danh sách ID bản ghi item_location")
    Set<Long> ids;

    @Schema(description = "Danh sách ID site")
    Set<Long> siteIds;

    @Schema(description = "Danh sách ID kho")
    Set<Long> warehouseIds;

    @Schema(description = "Danh sách ID vị trí kho")
    Set<Long> locationIds;

    @Schema(description = "Danh sách ID vật tư")
    Set<Long> itemIds;

    @Schema(description = "Danh sách ID lô; dùng includeWithoutLot để quyết định có lấy dòng không quản lý lô")
    Set<Long> lotIds;

    @Schema(description = "Danh sách mã site", example = "[\"HN\"]")
    Set<String> siteCodes;

    @Schema(description = "Danh sách mã kho", example = "[\"WH01\"]")
    Set<String> warehouseCodes;

    @Schema(description = "Danh sách mã/đường dẫn vị trí", example = "[\"BIN-A01\"]")
    Set<String> locationCodes;

    @Schema(description = "Danh sách mã vật tư", example = "[\"ITEM-001\"]")
    Set<String> itemCodes;

    @Schema(description = "Danh sách mã lô", example = "[\"LOT-2026-001\"]")
    Set<String> lotCodes;

    @Schema(description = "Danh sách loại vị trí", example = "[\"BIN\",\"STAGING\"]")
    Set<String> locationTypes;

    @Schema(description = "Danh sách đơn vị tính", example = "[\"EA\"]")
    Set<String> units;

    @Schema(description = "Danh sách trạng thái entity", example = "[1]")
    Set<Integer> statuses;

    @Builder.Default
    @Schema(description = "Có trả các dòng không quản lý lô hay không", defaultValue = "true")
    Boolean includeWithoutLot = Boolean.TRUE;

    @Builder.Default
    @Schema(description = "Có trả dòng mà toàn bộ onHand, allocated và available đều bằng 0 hay không", defaultValue = "false")
    Boolean includeZero = Boolean.FALSE;
}
