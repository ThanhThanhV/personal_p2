package com.xdp.inv.mobile.dto.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditMobileFilter {

    @Schema(description = "String")
    static final String DEFAULT_STRING = "#";

    @Schema(description = "Long")
    static final Long DEFAULT_LONG = -1L;

    @Schema(description = "Int")
    static final Integer DEFAULT_INT = -1;

    @Schema(description = "From ngày")
    Instant fromDate;

    @Schema(description = "To ngày")
    Instant toDate;

    @Builder.Default
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "ID kho hàng")
    Long warehouseId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Lọc đúng vị trí kiểm kê, -1 là tất cả")
    Long locationId = DEFAULT_LONG;

    public Long getLocationId() { return locationId == null ? DEFAULT_LONG : locationId; }

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;

    // 0: Viec toi yeu cau, 1: Viec toi phai lam, 2: Viec toi da hoan thanh
    @Builder.Default
    @Schema(description = "Trạng thái work")
    Integer statusWork = DEFAULT_INT;

    @Builder.Default
    @Schema(description = "Key word")
    String keyword = DEFAULT_STRING;

    public Long getSiteId() {
        if (siteId == null) {
            siteId = -11L;
        }
        return siteId;
    }

    public Long getWarehouseId() {
        if (warehouseId == null) {
            warehouseId = -11L;
        }
        return warehouseId;
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }
}
