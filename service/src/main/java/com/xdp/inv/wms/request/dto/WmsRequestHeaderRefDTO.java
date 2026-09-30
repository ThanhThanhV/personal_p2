package com.xdp.inv.wms.request.dto;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.operation.model.WmsTask;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Thông tin header tham chiếu WMS dùng cho màn hình chọn yêu cầu nhập/xuất kho")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestHeaderRefDTO {

    /** Tạo header tham chiếu cho REQ-GR còn số lượng có thể nhập kho. */
    public static WmsRequestHeaderRefDTO inbound(
            WmsRequestHeader header,
            int availableLineCount,
            double availableQuantity
    ) {
        return base(header)
                .availableLineCount(availableLineCount)
                .availableQuantity(availableQuantity)
                .build();
    }

    /** Tạo header tham chiếu cho REQ-GI kèm số liệu claim và xuất kho. */
    public static WmsRequestHeaderRefDTO outbound(
            WmsRequestHeader header,
            int availableLineCount,
            double requestedQuantity,
            double plannedQuantity,
            double pickedQuantity,
            double claimedQuantity,
            double issuedQuantity,
            double remainingToClaim
    ) {
        return base(header)
                .availableLineCount(availableLineCount)
                .availableQuantity(remainingToClaim)
                .requestedQuantity(requestedQuantity)
                .plannedQuantity(plannedQuantity)
                .pickedQuantity(pickedQuantity)
                .claimedQuantity(claimedQuantity)
                .issuedQuantity(issuedQuantity)
                .remainingToClaim(remainingToClaim)
                .build();
    }

    /** Tạo header nguồn cho GI từ chính Picking task, đồng thời giữ dấu vết REQ-GI. */
    public static WmsRequestHeaderRefDTO outboundPicking(
            WmsTask task,
            WmsRequestHeader request,
            int availableLineCount,
            double pickedQuantity,
            double claimedQuantity,
            double availableQuantity
    ) {
        return WmsRequestHeaderRefDTO.builder()
                .id(task.getId())
                .code(task.getCode())
                .type(task.getTaskType())
                .name(task.getDescription())
                .status(task.getStatus())
                .state(task.getState())
                .pickingTaskId(task.getId())
                .pickingTaskCode(task.getCode())
                .requestHeaderId(request != null ? request.getId() : null)
                .requestHeaderCode(request != null ? request.getCode() : null)
                .availableLineCount(availableLineCount)
                .pickedQuantity(pickedQuantity)
                .claimedQuantity(claimedQuantity)
                .remainingToClaim(availableQuantity)
                .availableQuantity(availableQuantity)
                .build();
    }

    /** Tạo header REQ-GI làm nguồn cho màn hình Picking. */
    public static WmsRequestHeaderRefDTO picking(
            WmsRequestHeader header,
            int availableLineCount,
            double requestedQuantity,
            double plannedQuantity,
            double pickedQuantity,
            double remainingToPlan
    ) {
        return base(header)
                .availableLineCount(availableLineCount)
                .availableQuantity(remainingToPlan)
                .requestedQuantity(requestedQuantity)
                .plannedQuantity(plannedQuantity)
                .pickedQuantity(pickedQuantity)
                .remainingToPlan(remainingToPlan)
                .build();
    }

    /** Tạo header REQ-TRANSFER còn số lượng chưa được điều chuyển thực tế. */
    public static WmsRequestHeaderRefDTO transfer(
            WmsRequestHeader header,
            int availableLineCount,
            double requestedQuantity,
            double availableQuantity
    ) {
        return base(header)
                .availableLineCount(availableLineCount)
                .requestedQuantity(requestedQuantity)
                .availableQuantity(availableQuantity)
                .build();
    }

    private static WmsRequestHeaderRefDTOBuilder base(WmsRequestHeader header) {
        return WmsRequestHeaderRefDTO.builder()
                .id(header.getId())
                .code(header.getCode())
                .type(header.getType())
                .mode(header.getMode())
                .name(header.getDescription())
                .status(header.getStatus())
                .state(header.getState());
    }

    @Schema(description = "Document ID", example = "1002390020")
    Long id;

    @Schema(description = "Document code", example = "REQ-GR-PO-001")
    String code;

    @Schema(description = "Document type (e.g. REQ-GR, REQ-GI, REQ-TRANSFER, REQ-ADJ, AUDIT)", example = "REQ-GR")
    String type;

    @Schema(description = "ID Picking task được chọn làm nguồn xuất kho", example = "80001")
    Long pickingTaskId;

    @Schema(description = "Mã Picking task được chọn làm nguồn xuất kho", example = "TSK-PICK-001")
    String pickingTaskCode;

    @Schema(description = "ID REQ-GI gốc của Picking task", example = "70001")
    Long requestHeaderId;

    @Schema(description = "Mã REQ-GI gốc của Picking task", example = "REQ-GI-001")
    String requestHeaderCode;

    @Schema(description = "Phương thức tạo yêu cầu kho", example = "DIRECT")
    String mode;

    @Schema(description = "Warehouse code", example = "WH-RAW-MAT")
    String warehouseCode;

    @Schema(description = "Description/Name", example = "Yêu cầu nhập nhựa PP")
    String name;

    @Schema(description = "Status of document", example = "1")
    Integer status;

    @Schema(description = "Execution state", example = "IN_PROGRESS")
    String state;

    @Schema(description = "Number of transaction lines that still have available quantity", example = "3")
    Integer availableLineCount;

    @Schema(description = "Total quantity still available across transaction lines", example = "125.5")
    Double availableQuantity;

    @Schema(description = "Tổng số lượng yêu cầu của tất cả dòng REQ-GI", example = "100.0")
    Double requestedQuantity;

    @Schema(description = "Tổng số lượng đã được các phiếu GI claim, không tính claim đã hủy", example = "60.0")
    Double claimedQuantity;

    @Schema(description = "Tổng số lượng đã được kéo vào Picking task còn hiệu lực", example = "60.0")
    Double plannedQuantity;

    @Schema(description = "Tổng số lượng đã xác nhận lấy hàng thực tế", example = "40.0")
    Double pickedQuantity;

    @Schema(description = "Tổng số lượng đã thực xuất bởi các phiếu GI đã duyệt", example = "40.0")
    Double issuedQuantity;

    @Schema(description = "Tổng số lượng còn có thể claim để tạo hoặc gửi duyệt GI", example = "40.0")
    Double remainingToClaim;

    @Schema(description = "Tổng số lượng còn được phép kéo vào Picking mới", example = "40.0")
    Double remainingToPlan;
}
