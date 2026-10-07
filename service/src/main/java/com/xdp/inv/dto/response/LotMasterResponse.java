package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Response DTO cho LotMaster - Spring Data JPA Projection Interface
 */
@Schema(name = "LotMasterResponse", description = "Thông tin lô tồn kho kèm mã danh mục liên quan")
public interface LotMasterResponse {

    @Schema(description = "Định danh lô", example = "1000000000001")
    Long getId();

    @Schema(description = "Mã lô", example = "LOT-20260918-001")
    String getCode();

    @Schema(description = "Mã hàng hóa", example = "PHONE-001")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getItemCode();

    @Schema(description = "ID hàng hóa")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    Long getItemId();

    @Schema(description = "Tên hàng hóa", example = "Điện thoại mẫu A")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getItemName();

    @Schema(description = "Thời điểm nhập kho", example = "2026-09-18T08:30:00Z")
    Instant getReceiverDate();

    @Schema(description = "Mã nhà máy", example = "SITE-HN")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getSiteCode();

    @Schema(description = "ID nhà máy")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    Long getSiteId();

    @Schema(description = "Tên nhà máy", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getSiteName();

    @Schema(description = "Mã kho", example = "WH-HN-01")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getWarehouseCode();

    @Schema(description = "ID kho")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    Long getWarehouseId();

    @Schema(description = "Tên kho", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getWarehouseName();

    @Schema(description = "Thời điểm hết hạn", example = "2027-09-18T08:30:00Z", nullable = true)
    Instant getExpiredDate();

    @Schema(description = "Mã vị trí kho", example = "A01-R01-B01", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getLocationCode();

    @Schema(description = "ID vị trí; null với lô cấp kho", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    Long getLocationId();

    @Schema(description = "Tên vị trí kho", example = "Kệ A01", nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    String getLocationName();

    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    String getLocationType();

    @Schema(description = "Tổng số lượng nhập vào lô", example = "100.000000")
    BigDecimal getQuantity();

    @Schema(description = "Số lượng còn khả dụng", example = "80.000000")
    BigDecimal getAvailable();

    @Schema(description = "Tổng giá trị tồn của lô", example = "10000000.000000")
    BigDecimal getTotalAmount();

    @Schema(description = "Trạng thái bản ghi", example = "1")
    Integer getStatus();

    @Schema(description = "Đơn vị tính", example = "CAI")
    String getUnit();

    @Schema(description = "Đơn giá của lô", example = "125000.000000")
    BigDecimal getUnitCost();

}
