package com.xdp.inv.dto.search;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.Set;

/**
 * Search DTO cho InvStatistic
 */
@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditSearch {

    // ===== Default constants =====
    @Schema(description = "String")
    static final String DEFAULT_STRING = "#";

    @Schema(description = "Long")
    static final Long DEFAULT_LONG = -1L;

    @Schema(description = "Int")
    static final Integer DEFAULT_INT = -1;

    static final Set<String> DEFAULT_STRING_SET = Set.of(DEFAULT_STRING);

    static final Set<Long> DEFAULT_LONG_SET = Set.of(DEFAULT_LONG);

    static final Set<Integer> DEFAULT_INT_SET = Set.of(DEFAULT_INT);

    @Builder.Default
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "ID kho hàng")
    Long warehouseId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Lọc đúng vị trí kiểm kê, -1 là tất cả")
    Long locationId = DEFAULT_LONG;

    public Long getLocationId() { return locationId == null ? DEFAULT_LONG : locationId; }

    @Builder.Default
    @Schema(description = "Mã kho hàng")
    String warehouseCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period = DEFAULT_STRING;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "From ngày")
    Instant fromDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "To ngày")
    Instant toDate;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;

    // 0: Viec toi yeu cau, 1: Viec toi phai lam, 2: Viec toi da hoan thanh
    @Builder.Default
    @Schema(description = "Trạng thái work")
    Integer statusWork = DEFAULT_INT;

    @Builder.Default
    @Schema(description = "Creators")
    Set<String> creators = DEFAULT_STRING_SET;

    public void setCreators(Set<String> creators) {
        this.creators = ObjectUtils.isEmpty(creators) ? DEFAULT_STRING_SET : creators;
    }

    public void setStatusWork(Integer statusWork) {
        this.statusWork = ObjectUtils.isEmpty(statusWork) ? DEFAULT_INT : statusWork;
    }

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

    public String getCode() {
        if (code == null || code.isEmpty()) {
            return "#";
        }
        return code.toUpperCase();
    }

    public String getPeriod() {
        if (period == null || period.isEmpty()) {
            return "#";
        }
        return period.toUpperCase();
    }

    public String getSiteCode() {
        if (siteCode == null || siteCode.isEmpty()) {
            return "#";
        }
        return siteCode.toUpperCase();
    }

    public String getWarehouseCode() {
        if (warehouseCode == null || warehouseCode.isEmpty()) {
            return "#";
        }
        return warehouseCode.toUpperCase();
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

}
