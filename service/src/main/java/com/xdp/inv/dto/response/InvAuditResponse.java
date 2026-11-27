package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Response DTO cho InvStatistic - Spring Data JPA Projection Interface
 */
@Schema(description = "Ảnh đầu phiếu kiểm kê theo phạm vi nhà máy/kho/vị trí; "
        + "mỗi bộ hàng/nhà máy/kho/vị trí chỉ có một chi tiết")
public interface InvAuditResponse {

    @JsonIgnore
    Long getSiteId();

    @JsonIgnore
    Long getWarehouseId();

    @Schema(description = "ID đầu phiếu kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    Long getId();

    @Schema(description = "ID vị trí kiểm kê; null ở cấp kho", accessMode = Schema.AccessMode.READ_ONLY)
    Long getLocationId();

    @Schema(description = "Mã vị trí kiểm kê; trống ở cấp kho", accessMode = Schema.AccessMode.READ_ONLY)
    String getLocationCode();

    @Schema(description = "Mã phiếu kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    String getCode();

    @Schema(description = "Tên phiếu kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    String getName();

    //kỳ kiểm kê
    @Schema(description = "Kỳ kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    String getPeriod();

    @Schema(description = "Mã kho thuộc phạm vi phiếu", accessMode = Schema.AccessMode.READ_ONLY)
    String getWarehouseCode();

    @Schema(description = "Mã nhà máy thuộc phạm vi phiếu", accessMode = Schema.AccessMode.READ_ONLY)
    String getSiteCode();

    @Schema(description = "Mục đích kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    String getPurpose();

    //ngày kiểm kê
    @Schema(description = "Thời điểm bắt đầu phạm vi kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    Instant getFromDate();

    @Schema(description = "Thời điểm kết thúc phạm vi kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    Instant getToDate();

    @Schema(description = "Ghi chú kiểm kê", accessMode = Schema.AccessMode.READ_ONLY)
    String getDescription();

    @Schema(description = "Trạng thái workflow của phiếu", accessMode = Schema.AccessMode.READ_ONLY)
    Integer getStatus();

    @Schema(description = "Người tạo", accessMode = Schema.AccessMode.READ_ONLY)
    String getCreateBy();

    @Schema(description = "Thời điểm tạo", accessMode = Schema.AccessMode.READ_ONLY)
    Instant getCreateDate();

    @Schema(description = "Người cập nhật cuối", accessMode = Schema.AccessMode.READ_ONLY)
    String getUpdateBy();

    @Schema(description = "Thời điểm cập nhật cuối", accessMode = Schema.AccessMode.READ_ONLY)
    Instant getModifiedDate();

}
