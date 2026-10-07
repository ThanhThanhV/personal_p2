package com.xdp.inv.report.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Getter
@Setter
@Schema(description = "Điều kiện tìm kiếm báo cáo nhập-xuất-tồn mới từ bảng tổng hợp tháng")
public class InventoryBalanceReportRequest {

    @Schema(
        description = "Tháng đầu kỳ. Để trống cả hai tháng sẽ lấy tháng đã chốt gần nhất",
        example = "2026-01-01")
    private LocalDate fromMonth;

    @Schema(
        description = "Tháng cuối kỳ. Chỉ truyền một đầu thì báo cáo đúng tháng đó",
        example = "2026-08-01")
    private LocalDate toMonth;

    @Schema(
        description =
            "Thời điểm cuối lấy dữ liệu phát sinh. Để trống sẽ dùng thời điểm gọi API")
    private Instant asOf;

    @Schema(
        description =
            "Cấp báo cáo. WAREHOUSE gom tồn trực tiếp tại kho và mọi vị trí con; LOCATION bung từng vị trí",
        defaultValue = "WAREHOUSE")
    private InventoryBalanceScope scope = InventoryBalanceScope.WAREHOUSE;

    @Schema(
        description = "Từ khóa tìm theo mã/tên nhà máy, kho, vị trí hoặc hàng hóa",
        example = "TPS20078")
    private String keyword;

    @Schema(description = "Danh sách ID nhà máy")
    private List<Long> siteIds;

    @Schema(description = "Danh sách mã nhà máy")
    private List<String> siteCodes;

    @Schema(description = "Danh sách ID kho")
    private List<Long> warehouseIds;

    @Schema(description = "Danh sách mã kho")
    private List<String> warehouseCodes;

    @Schema(description = "Danh sách loại kho")
    private List<String> warehouseTypes;

    @Schema(description = "Danh sách ID vị trí; chỉ có tác dụng khi scope=LOCATION")
    private List<Long> locationIds;

    @Schema(description = "Danh sách mã vị trí; chỉ có tác dụng khi scope=LOCATION")
    private List<String> locationCodes;

    @Schema(description = "Danh sách loại vị trí; chỉ có tác dụng khi scope=LOCATION")
    private List<String> locationTypes;

    @Schema(description = "Danh sách ID hàng hóa")
    private List<Long> itemIds;

    @Schema(description = "Danh sách mã hàng hóa")
    private List<String> itemCodes;

    @Schema(description = "Danh sách tên hàng hóa cần khớp chính xác, không phân biệt hoa thường")
    private List<String> itemNames;

    @Schema(description = "Danh sách ID loại hàng hóa")
    private List<Long> goodsTypeIds;

    @Schema(description = "Danh sách mã loại hàng hóa")
    private List<String> goodsTypeCodes;

    @Schema(description = "Danh sách ID nhóm hàng hóa")
    private List<Long> goodsGroupIds;

    @Schema(description = "Danh sách mã nhóm hàng hóa")
    private List<String> goodsGroupCodes;

    @Schema(description = "Danh sách phương pháp tính giá", example = "[\"AVERAGE\",\"FIFO\"]")
    private List<String> pricingMethods;

    @Schema(description = "Danh sách đơn vị tính cơ sở")
    private List<String> units;

    @Schema(
        description =
            "Chỉ lấy hàng hóa được quản lý tồn kho. Mặc định false để tương thích inventory-report cũ",
        defaultValue = "false")
    private Boolean stockOnly = Boolean.FALSE;

    @Schema(
        description = "Hiển thị cả dòng có toàn bộ số lượng và giá trị bằng 0",
        defaultValue = "false")
    private Boolean includeZeroRows = Boolean.FALSE;

    /** Giá trị nội bộ nhận từ query parameter, không thuộc JSON payload. */
    @JsonIgnore
    @Schema(hidden = true)
    private Integer page = 0;

    /** Giá trị nội bộ nhận từ query parameter, không thuộc JSON payload. */
    @JsonIgnore
    @Schema(hidden = true)
    private Integer size = 50;

    @Schema(description = "Cột sắp xếp", defaultValue = "ITEM_CODE")
    private InventoryBalanceSort sortBy = InventoryBalanceSort.ITEM_CODE;

    @Schema(
        description = "Chiều sắp xếp: ASC hoặc DESC",
        defaultValue = "ASC",
        allowableValues = {"ASC", "DESC"})
    private String sortDirection = "ASC";
}
