package com.xdp.inv.migrate.dto.syncaudit;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Bộ lọc tra soát việc chuyển GR từ SCM-PO sang SCM-INV")
public class GrPoSyncAuditRequest {

    @Schema(description = "Danh sách mã GR cần tra soát")
    private List<String> codes;

    @Schema(description = "Tìm gần đúng theo mã GR hoặc mã giao dịch")
    private String keyword;

    @Schema(description = "Lọc từ ngày chứng từ PO", example = "2026-08-01")
    private LocalDate fromDate;

    @Schema(description = "Lọc đến ngày chứng từ PO", example = "2026-08-31")
    private LocalDate toDate;

    @Schema(description = "Trạng thái: NOT_IN_INV, SYNC_ERROR, SYNCED, SYNC_PENDING")
    private List<String> states;

    @Builder.Default
    @Schema(description = "Số trang, bắt đầu từ 0", defaultValue = "0")
    private Integer page = 0;

    @Builder.Default
    @Schema(description = "Số bản ghi mỗi trang, tối đa 500", defaultValue = "50")
    private Integer size = 50;
}
