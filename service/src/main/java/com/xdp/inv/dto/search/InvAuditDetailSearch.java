package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class InvAuditDetailSearch {
    @Schema(description = "Từ khóa tìm chứa mã/ tên hàng hóa và mã lô; bỏ trống hoặc # không lọc")
    String keyword;
    @Schema(description = "Trạng thái dòng kiểm kê; # hoặc bỏ trống lấy tất cả")
    String state;
    @Schema(description = "Phạm vi lưu trữ: WAREHOUSE chỉ lấy lô cấp kho có locationId null; "
            + "LOCATION chỉ lấy lô có đầy đủ nhà máy/kho/vị trí hợp lệ. Không truyền, null, rỗng hoặc # lấy cả hai. "
            + "Lọc theo vị trí thực của lô, không suy ra từ header kiểm kê.",
            allowableValues = {"#", "WAREHOUSE", "LOCATION"}, defaultValue = "#", example = "WAREHOUSE")
    String storageScope;
    @Schema(description = "ID nhà máy, phải lớn hơn 0; ưu tiên ID và bỏ qua siteCode khi có ID")
    Long siteId;
    @Schema(description = "Mã nhà máy chính xác; dùng khi không truyền siteId")
    String siteCode;
    @Schema(description = "ID kho, phải lớn hơn 0; ưu tiên ID và bỏ qua warehouseCode khi có ID")
    Long warehouseId;
    @Schema(description = "Mã kho chính xác; dùng khi không truyền warehouseId")
    String warehouseCode;
    @Schema(description = "ID vị trí, phải lớn hơn 0; ưu tiên ID và bỏ qua locationCode khi có ID")
    Long locationId;
    @Schema(description = "Mã vị trí chính xác; dùng khi không truyền locationId")
    String locationCode;
    @Schema(description = "ID hàng hóa, phải lớn hơn 0; ưu tiên ID và bỏ qua itemCode khi có ID")
    Long itemId;
    @Schema(description = "Tìm chứa mã hàng hóa; dùng khi không truyền itemId")
    String itemCode;
    @Schema(description = "ID lô, phải lớn hơn 0; ưu tiên ID và bỏ qua lotCode khi có ID")
    Long lotId;
    @Schema(description = "Tìm chứa mã lô; dùng khi không truyền lotId")
    String lotCode;
    @Schema(description = "Trạng thái dòng; -1 hoặc bỏ trống lấy tất cả")
    Integer status;

    private static String normalized(String value) {
        return value == null || value.isBlank() ? "#" : value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    // Gia tri noi bo -1 giup bind BIGINT ro rang, tranh tham so NULL khong ro kieu tren PostgreSQL.
    public Long getSiteId() { return siteId == null ? -1L : siteId; }
    public Long getWarehouseId() { return warehouseId == null ? -1L : warehouseId; }
    public Long getLocationId() { return locationId == null ? -1L : locationId; }
    public Long getItemId() { return itemId == null ? -1L : itemId; }
    public Long getLotId() { return lotId == null ? -1L : lotId; }

    public String getKeyword() { return normalized(keyword); }
    public String getState() { return normalized(state); }
    public String getStorageScope() { return normalized(storageScope); }
    public String getSiteCode() { return normalized(siteCode); }
    public String getWarehouseCode() { return normalized(warehouseCode); }
    public String getLocationCode() { return normalized(locationCode); }
    public String getItemCode() { return normalized(itemCode); }
    public String getLotCode() { return normalized(lotCode); }
    public Integer getStatus() { return status == null ? -1 : status; }

    /** Chan bo loc sai thay vi am tham lay toan bo du lieu. */
    public void validateFilters() {
        if (!java.util.Set.of("#", "WAREHOUSE", "LOCATION").contains(getStorageScope())) {
            throw new com.xdp.lib.exceptions.BusinessException(
                    com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.inv_audit_validate_search, "storageScope", storageScope);
        }
        Long[] ids = {siteId, warehouseId, locationId, itemId, lotId};
        String[] fields = {"siteId", "warehouseId", "locationId", "itemId", "lotId"};
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] != null && ids[i] <= 0) {
                throw new com.xdp.lib.exceptions.BusinessException(
                        com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.inv_audit_validate_search, fields[i], ids[i]);
            }
        }
    }
}
