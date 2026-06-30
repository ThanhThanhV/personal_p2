/*
package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

*/
/**
 * DTO cho tiêu chí tìm kiếm lot nâng cao
 *//*

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class LotAdvancedSearch {

    */
/**
     * Danh sách ID site
     *//*

    @Schema(description = "Nhà máy ids")
    private List<Long> siteIds;

    */
/**
     * Danh sách ID warehouse
     *//*

    @Schema(description = "Kho ids")
    private List<Long> warehouseIds;

    */
/**
     * Danh sách ID item
     *//*

    @Schema(description = "Vật tư/hàng hóa ids")
    private List<Long> itemIds;

    */
/**
     * Danh sách trạng thái
     *//*

    @Schema(description = "Statuses")
    private List<Integer> statuses;

    */
/**
     * Khoảng thời gian
     *//*

    @Schema(description = "Ngày range")
    private DateRange dateRange;

    */
/**
     * Khoảng số lượng
     *//*

    @Schema(description = "Số lượng range")
    private QuantityRange quantityRange;

    */
/**
     * Khoảng giá đơn vị
     *//*

    @Schema(description = "Unit giá vốn range")
    private UnitCostRange unitCostRange;

    */
/**
     * Từ khóa tìm kiếm (code, itemCode, itemName)
     *//*

    @Schema(description = "Keywords")
    private List<String> keywords;

    */
/**
     * Sắp xếp theo trường nào
     *//*

    @Schema(description = "Sort by")
    private String sortBy;

    */
/**
     * Hướng sắp xếp (ASC, DESC)
     *//*

    @Schema(description = "Sort direction")
    private String sortDirection;

    */
/**
     * Có bao gồm lot đã đóng không
     *//*

    @Builder.Default
    @Schema(description = "Include closed lots")
    private Boolean includeClosedLots = false;

    */
/**
     * Có bao gồm lot hết hạn không
     *//*

    @Builder.Default
    @Schema(description = "Include expired lots")
    private Boolean includeExpiredLots = false;

    */
/**
     * DTO cho khoảng thời gian
     *//*

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DateRange {
        private String startDate;
        private String endDate;
        private String dateField; // createDate, receiverDate, expiredDate
    }

    */
/**
     * DTO cho khoảng số lượng
     *//*

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QuantityRange {
        private Double minQuantity;
        private Double maxQuantity;
    }

    */
/**
     * DTO cho khoảng giá đơn vị
     *//*

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UnitCostRange {
        private Double minUnitCost;
        private Double maxUnitCost;
    }
}

*/
