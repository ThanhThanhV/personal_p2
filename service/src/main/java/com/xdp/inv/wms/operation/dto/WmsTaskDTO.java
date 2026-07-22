package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS Warehouse Execution Task (Put-away, Picking, Transfer)")
public class WmsTaskDTO {

    @Schema(description = "Task ID", example = "1002300099")
    private Long id;

    @Schema(description = "Company ID", example = "1")
    private Long companyId;

    @Schema(description = "Task code", example = "TSK-PUT-2026-0001")
    private String code;

    @Schema(description = "Task type (PUT_AWAY, PICKING, TRANSFER)", example = "PUT_AWAY")
    private String taskType;

    @Schema(description = "Reference document type (GR, GI, TRN, WMS_REQUEST)", example = "GR")
    private String refType;

    @Schema(description = "Reference document code", example = "GR-2026-0001")
    private String refCode;

    @Schema(description = "Site code", example = "SITE-01")
    private String siteCode;

    @Schema(description = "Warehouse ID", example = "1002")
    private Long warehouseId;

    @Schema(description = "Warehouse code where the task takes place", example = "WH-RAW-MAT")
    private String warehouseCode;

    @Schema(description = "Username of the operator assigned to this task", example = "john_wms")
    private String operatorId;

    @Schema(description = "Task state (NEW, IN_PROGRESS, COMPLETED, CANCELLED)", example = "NEW")
    private String state;

    @Schema(description = "Creator username", example = "system")
    private String createBy;

    @Schema(description = "Creation timestamp")
    private Instant createDate;

    @Schema(description = "Last update username", example = "system")
    private String updateBy;

    @Schema(description = "Last modification timestamp")
    private Instant modifiedDate;

    @Schema(description = "List of task detail lines")
    private List<WmsTaskDetailDTO> details;
}
