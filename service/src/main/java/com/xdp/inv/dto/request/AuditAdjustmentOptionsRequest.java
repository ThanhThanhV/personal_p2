package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/** Bo loc dung chung cho desktop/mobile chon nguon dieu chinh kiem ke. */
@Getter
@Setter
public class AuditAdjustmentOptionsRequest {
    @NotBlank
    @Pattern(regexp = "ADJ-IN|ADJ-OUT")
    @Schema(description = "Chiều điều chỉnh: tăng ADJ-IN hoặc giảm ADJ-OUT", example = "ADJ-OUT", requiredMode = Schema.RequiredMode.REQUIRED)
    private String direction;

    @Size(max = 100)
    @Schema(description = "Tìm mã kiểm kê chứa chuỗi này")
    private String auditCode;

    @Size(max = 50)
    @Schema(description = "Các mã kiểm kê đã chọn để lấy dòng từ nhiều phiếu. API danh sách phiếu có thể bỏ trống; API chi tiết bắt buộc chọn ít nhất một mã.")
    private Set<@NotBlank @Size(max = 100) String> auditCodes = new LinkedHashSet<>();

    @Size(max = 100)
    private String itemCode;
    @Size(max = 100)
    private String lotCode;
    @Positive
    private Long siteId;
    @Positive
    private Long warehouseId;
    @Positive
    @Schema(description = "Lọc vị trí của dòng kiểm kê")
    private Long locationId;

    @Size(max = 100)
    @Schema(description = "Mã nhà máy chính xác khi không có ID hoặc danh sách mã")
    private String siteCode;

    @Size(max = 100)
    @Schema(description = "Chọn nhiều ID nhà máy, tối đa 100; gộp với ID đơn, ưu tiên trước mã. Bỏ trống hoặc [] không lọc.")
    private Set<@NotNull @Positive Long> siteIds = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Chọn nhiều mã nhà máy chính xác, tối đa 100; dùng khi không có ID. Bỏ trống/[]/# không lọc; ưu tiên danh sách mã trước mã đơn.")
    private Set<@NotBlank @Size(max = 100) String> siteCodes = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Mã kho chính xác khi không có ID hoặc danh sách mã")
    private String warehouseCode;

    @Size(max = 100)
    @Schema(description = "Chọn nhiều ID kho, tối đa 100; gộp với ID đơn, ưu tiên trước mã. Bỏ trống hoặc [] không lọc.")
    private Set<@NotNull @Positive Long> warehouseIds = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Chọn nhiều mã kho chính xác, tối đa 100; dùng khi không có ID. Bỏ trống/[]/# không lọc; ưu tiên danh sách mã trước mã đơn.")
    private Set<@NotBlank @Size(max = 100) String> warehouseCodes = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Mã vị trí chính xác khi không có ID hoặc danh sách mã")
    private String locationCode;

    @Size(max = 100)
    @Schema(description = "Chọn nhiều ID vị trí, tối đa 100; gộp với ID đơn, ưu tiên trước mã. Bỏ trống hoặc [] không lọc.")
    private Set<@NotNull @Positive Long> locationIds = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Chọn nhiều mã vị trí chính xác, tối đa 100; dùng khi không có ID. Bỏ trống/[]/# không lọc; ưu tiên danh sách mã trước mã đơn.")
    private Set<@NotBlank @Size(max = 100) String> locationCodes = new LinkedHashSet<>();

    @Positive
    @Schema(description = "ID hàng hóa; được gộp với itemIds, ưu tiên trước mã")
    private Long itemId;

    @Size(max = 100)
    @Schema(description = "Chọn nhiều ID hàng hóa, tối đa 100; gộp với ID đơn, ưu tiên trước mã. Bỏ trống hoặc [] không lọc.")
    private Set<@NotNull @Positive Long> itemIds = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Chọn nhiều mã hàng hóa chính xác, tối đa 100; dùng khi không có ID. Bỏ trống/[]/# không lọc; ưu tiên danh sách mã trước mã đơn.")
    private Set<@NotBlank @Size(max = 100) String> itemCodes = new LinkedHashSet<>();

    @Positive
    @Schema(description = "ID lô; được gộp với lotIds, ưu tiên trước mã")
    private Long lotId;

    @Size(max = 100)
    @Schema(description = "Chọn nhiều ID lô, tối đa 100; gộp với ID đơn, ưu tiên trước mã. Bỏ trống hoặc [] không lọc.")
    private Set<@NotNull @Positive Long> lotIds = new LinkedHashSet<>();

    @Size(max = 100)
    @Schema(description = "Chọn nhiều mã lô chính xác, tối đa 100; dùng khi không có ID. Bỏ trống/[]/# không lọc; ưu tiên danh sách mã trước mã đơn.")
    private Set<@NotBlank @Size(max = 100) String> lotCodes = new LinkedHashSet<>();

    /** Bao ve caller noi bo cung nhu Bean Validation tai API. */
    public boolean validSelectionFilters() {
        for (Long id : new Long[]{siteId, warehouseId, locationId, itemId, lotId}) {
            if (id != null && id <= 0) return false;
        }
        for (Set<Long> ids : java.util.Arrays.asList(siteIds, warehouseIds, locationIds, itemIds, lotIds)) {
            if (ids != null && (ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id <= 0))) return false;
        }
        for (Set<String> codes : java.util.Arrays.asList(siteCodes, warehouseCodes, locationCodes, itemCodes, lotCodes)) {
            if (codes != null && (codes.size() > 100 || codes.stream().anyMatch(
                    code -> code == null || code.isBlank() || code.length() > 100))) return false;
        }
        for (String code : new String[]{siteCode, warehouseCode, locationCode, itemCode, lotCode, auditCode}) {
            if (code != null && code.length() > 100) return false;
        }
        return true;
    }

}
