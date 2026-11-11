package com.xdp.inv.warehouse_location.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import java.util.List;

// Chọn nhiều kho → khu vực; nhiều khu vực → kệ; nhiều kệ → hàng vị trí.
// Danh sách khác cấp kết hợp bằng AND; nhiều giá trị cùng cấp kết hợp bằng OR.
@Getter
@Setter
@Schema(description = "Bộ lọc danh mục vị trí dùng chung; không cần khoảng ngày, rỗng không lọc")
@Deprecated(forRemoval = true)
public class WarehouseLocationOptionsRequest {
    @Schema(description = "Danh sách ID nhà máy; chọn nhiều, rỗng không lọc")
    private List<Long> siteIds;

    @Schema(description = "Danh sách mã nhà máy; chọn nhiều, rỗng không lọc")
    private List<String> siteCodes;

    @Schema(description = "Danh sách ID kho; chọn nhiều, rỗng không lọc")
    private List<Long> warehouseIds;

    @Schema(description = "Danh sách mã kho; chọn nhiều, rỗng không lọc")
    private List<String> warehouseCodes;

    @Schema(description = "Danh sách ID khu vực; chọn nhiều, rỗng không lọc")
    private List<Long> zoneIds;

    @Schema(description = "Danh sách mã khu vực; chọn nhiều, rỗng không lọc")
    private List<String> zoneCodes;

    @Schema(description = "Danh sách ID kệ; chọn nhiều, rỗng không lọc")
    private List<Long> rackIds;

    @Schema(description = "Danh sách mã kệ; chọn nhiều, rỗng không lọc")
    private List<String> rackCodes;

    @Schema(description = "Tìm gần đúng mã/tên vị trí")
    private String keyword;

    @Schema(description = "Trạng thái danh mục; null lấy cả đang dùng và ngừng dùng để tra cứu lịch sử")
    private Integer status;
}
