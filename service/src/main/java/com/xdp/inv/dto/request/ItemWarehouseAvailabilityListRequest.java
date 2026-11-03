package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.Instant;
import java.util.Set;

@Data
@Schema(description = "Bộ lọc danh sách tồn không phân trang. Cần có bộ lọc nhà máy và hàng hóa.")
public class ItemWarehouseAvailabilityListRequest {

    @Schema(description = "ID nhà máy")
    private Set<Long> siteIds;
    @Schema(description = "Mã nhà máy")
    private Set<String> siteCodes;
    @Schema(description = "ID hàng hóa")
    private Set<Long> itemIds;
    @Schema(description = "Mã hàng hóa")
    private Set<String> itemCodes;
    @Schema(description = "ID kho")
    private Set<Long> warehouseIds;
    @Schema(description = "Mã kho")
    private Set<String> warehouseCodes;
    @Schema(description = "ID vị trí tồn chính thức")
    private Set<Long> locationIds;
    @Schema(description = "Mã vị trí tồn chính thức")
    private Set<String> locationCodes;

    @Schema(description = "Đầu khoảng, Instant ISO-8601", example = "2026-10-01T00:00:00+07:00")
    private Instant fromDate;
    @Schema(description = "Cuối khoảng exclusive, Instant ISO-8601", example = "2026-11-01T00:00:00+07:00")
    private Instant toDate;

    @Schema(description = "Cách nhóm summary. Mặc định SITE", defaultValue = "SITE")
    private ModeSum modeSum = ModeSum.SITE;

    public ModeSum getModeSum() {
        return modeSum == null ? ModeSum.SITE : modeSum;
    }

    public enum ModeSum {
        SITE, ITEM, WAREHOUSE, SITE_ITEM, SITE_WAREHOUSE_ITEM, NONE
    }
}
