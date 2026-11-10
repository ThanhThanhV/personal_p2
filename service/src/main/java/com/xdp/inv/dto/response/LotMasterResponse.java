package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Response DTO cho LotMaster; metadata được bổ sung từ MD sau khi đọc Kho
 */
@Schema(name = "LotMasterResponse", description = "Thông tin lô tồn kho kèm mã danh mục liên quan")
@Data
@NoArgsConstructor
public class LotMasterResponse {

    @Schema(description = "Định danh lô", example = "1000000000001")
    private Long id;

    @Schema(description = "Mã lô", example = "LOT-20260918-001")
    private String code;

    @Schema(description = "Mã hàng hóa", example = "PHONE-001")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String itemCode;

    @Schema(description = "ID hàng hóa")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Long itemId;

    @Schema(description = "Tên hàng hóa", example = "Điện thoại mẫu A")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String itemName;

    @Schema(description = "Thời điểm nhập kho", example = "2026-09-18T08:30:00Z")
    private Instant receiverDate;

    @Schema(description = "Mã nhà máy", example = "SITE-HN")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String siteCode;

    @Schema(description = "ID nhà máy")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Long siteId;

    @Schema(description = "Tên nhà máy", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String siteName;

    @Schema(description = "Mã kho", example = "WH-HN-01")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String warehouseCode;

    @Schema(description = "ID kho")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Long warehouseId;

    @Schema(description = "Tên kho", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String warehouseName;

    @Schema(description = "Thời điểm hết hạn", example = "2027-09-18T08:30:00Z", nullable = true)
    private Instant expiredDate;

    @Schema(description = "Mã vị trí kho", example = "A01-R01-B01", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String locationCode;

    @Schema(description = "ID vị trí; null với lô cấp kho", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Long locationId;

    @Schema(description = "Tên vị trí kho", example = "Kệ A01", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String locationName;

    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    private String locationType;

    @Schema(description = "Tổng số lượng nhập vào lô", example = "100.000000")
    private BigDecimal quantity;

    @Schema(description = "Số lượng còn khả dụng", example = "80.000000")
    private BigDecimal available;

    @Schema(description = "Tổng giá trị tồn của lô", example = "10000000.000000")
    private BigDecimal totalAmount;

    @Schema(description = "Trạng thái bản ghi", example = "1")
    private Integer status;

    @Schema(description = "Đơn vị tính", example = "CAI")
    private String unit;

    @Schema(description = "Đơn giá của lô", example = "125000.000000")
    private BigDecimal unitCost;


    @Schema(description = "Đường dẫn tên vị trí kho lấy từ MD", hidden = true)
    @JsonIgnore
    private String locationPathName;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotMasterResponse(
            Long id, String code, Long itemId, Instant receiverDate, Long siteId, Long warehouseId,
            Instant expiredDate, Long locationId, String locationType, BigDecimal quantity, BigDecimal available,
            BigDecimal totalAmount, Integer status, String unit, BigDecimal unitCost) {
        this.id = id;
        this.code = code;
        this.itemId = itemId;
        this.receiverDate = receiverDate;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.expiredDate = expiredDate;
        this.locationId = locationId;
        this.locationType = locationType;
        this.quantity = quantity;
        this.available = available;
        this.totalAmount = totalAmount;
        this.status = status;
        this.unit = unit;
        this.unitCost = unitCost;
    }

    public LotMasterResponse(Long id, String code, String itemCode, Long itemId, String itemName, Instant receiverDate, String siteCode, Long siteId, String siteName, String warehouseCode, Long warehouseId, String warehouseName, Instant expiredDate, String locationCode, Long locationId, String locationName, String locationType, BigDecimal quantity, BigDecimal available, BigDecimal totalAmount, Integer status, String unit, BigDecimal unitCost) {
        this.id = id;
        this.code = code;
        this.itemCode = itemCode;
        this.itemId = itemId;
        this.itemName = itemName;
        this.receiverDate = receiverDate;
        this.siteCode = siteCode;
        this.siteId = siteId;
        this.siteName = siteName;
        this.warehouseCode = warehouseCode;
        this.warehouseId = warehouseId;
        this.warehouseName = warehouseName;
        this.expiredDate = expiredDate;
        this.locationCode = locationCode;
        this.locationId = locationId;
        this.locationName = locationName;
        this.locationType = locationType;
        this.quantity = quantity;
        this.available = available;
        this.totalAmount = totalAmount;
        this.status = status;
        this.unit = unit;
        this.unitCost = unitCost;
    }
}
