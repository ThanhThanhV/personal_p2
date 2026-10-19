package com.xdp.inv.wms.request.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Đầu yêu cầu kho WMS: REQ-GR, REQ-GI, REQ-TRANSFER hoặc REQ-ADJ")
public class WmsRequestHeaderDTO extends XDPBaseDTO {

    @Schema(description = "Mã yêu cầu kho, chữ hoa không dấu/số hoặc - _ ., tối đa 50 ký tự; không đổi mã sau khi tạo",
            maxLength = 50)
    String code;

    @Schema(description = "Loại yêu cầu kho",
            allowableValues = {"REQ-GR", "REQ-GI", "REQ-TRANSFER", "REQ-ADJ"},
            example = "REQ-TRANSFER")
    String type;

    @Schema(
            description = "Inbound request mode. FE sends 1 for DIRECT or 2 for PO; API stores/returns text.",
            allowableValues = {"1", "2", "DIRECT", "PO"},
            example = "1"
    )
    String mode;

    @Schema(description = "Trạng thái thực hiện nghiệp vụ (NEW / IN_PROGRESS / COMPLETED / CANCELLED)")
    String state;

    @Schema(description = "Tự động đẩy sang Layer 1 khi duyệt (Auto Push)")
    Boolean autoPush;

    @Schema(description = "ID bộ phận yêu cầu; với REQ-TRANSFER là bộ phận nhận")
    Long orgId;

    @Schema(description = "Mã bộ phận yêu cầu; với REQ-TRANSFER là bộ phận nhận")
    String orgCode;

    @Schema(description = "ID bộ phận chuyển hàng từ nguồn của REQ-TRANSFER")
    Long fromOrgId;

    @Schema(description = "Mã bộ phận chuyển hàng từ nguồn của REQ-TRANSFER")
    String fromOrgCode;

    @Schema(description = "Nhà cung cấp")
    String supplier;

    @Schema(description = "Ngày nhận/giao dự kiến")
    Instant expectedDate;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Diễn giải lý do đóng phần còn lại của yêu cầu")
    String closeReason;

    @Schema(description = "Mã lý do đóng phần còn lại của yêu cầu")
    String closeReasonCode;

    @Schema(description = "Người đóng yêu cầu")
    String closedBy;

    @Schema(description = "Thời điểm đóng yêu cầu")
    Instant closedAt;

    @Schema(description = "Phiên bản cấu hình WMS đã chốt khi yêu cầu bắt đầu workflow")
    String wmsConfigVersion;

    @Schema(description = "ID loại yêu cầu danh mục")
    Long cateRequestId;

    @Schema(description = "Mã loại yêu cầu danh mục")
    String cateRequestCode;

    @Schema(description = "Cờ điều khiển ném lỗi ngay (true) hay gom báo lỗi theo dòng (false)")
    @Builder.Default
    Boolean showError = true;

    @Builder.Default
    @Schema(description = "Cấu hình workflow dạng Map")
    Map<String, Object> workflowConfig = new HashMap<>();

    @Schema(description = "Danh sách các tác vụ vận hành liên quan")
    List<WmsTaskDTO> tasks;

    @Schema(description = "Số lượng tác vụ vận hành liên quan")
    Integer taskCount;

    // Người yeu cầu
    Long requesterId;
    // Ngày yêu cầu
    Instant requestingDate;
    // Loai nghiep vu
    Long businessTypeId;

    @Schema(description = "Loại chứng từ nguồn ở service khác tạo ra yêu cầu", example = "MAINTENANCE_ORDER")
    String refType;

    @Schema(description = "ID chứng từ nguồn", example = "677118891727616")
    Long refId;

    public void buildConfigWorkflow() {
        if (workflowConfig == null) {
            workflowConfig = new HashMap<>();
        }
        workflowConfig.put("refApp", "scm-inv-service");
        workflowConfig.put("refEntity", "wms_request_header");
        workflowConfig.put("refType", type);
        workflowConfig.put("refId", getId());
    }

}
