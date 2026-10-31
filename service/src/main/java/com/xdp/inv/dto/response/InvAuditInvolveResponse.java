package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.InvAudit;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Phiếu kiểm kê và snapshot người tham gia/workflow theo phạm vi kho/vị trí")
public class InvAuditInvolveResponse {

    @Schema(description = "Mã định danh (ID)")
    private Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;

    @Schema(description = "Tên đối tượng")
    private String name;

    // Kỳ kiểm kê

    @Schema(description = "Kỳ kiểm kê")
    private String period;

    // Ngày kiểm kê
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


    @Schema(description = "Mô tả / Ghi chú")
    private String description;

    @Schema(description = "Mã kho hàng")
    private String warehouseCode;

    @Schema(description = "ID kho thuộc phạm vi kiểm kê")
    private Long warehouseId;


    @Schema(description = "Vị trí kiểm kê; null cho phạm vi kho/phiếu cũ")
    private Long locationId;

    @Schema(description = "Mã vị trí kiểm kê")
    private String locationCode;

    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

    @Schema(description = "ID nhà máy thuộc phạm vi kiểm kê")
    private Long siteId;

    // Muc dich

    @Schema(description = "Mục đích kiểm kê")
    private String purpose;


    @Schema(description = "Update Kiểm kê")
    private Boolean updateAudit;

    // Thong tin ben Quy trinh

    @Schema(description = "ID người chịu trách nhiệm")
    String responsibleId;

    @Schema(description = "ID process instance")
    Long processInstanceId;

    @Schema(description = "Trạng thái xử lý")
    String state;


    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;

    @Schema(description = "Người tạo bản ghi")
    private String createBy;

    @Schema(description = "Ngày tạo bản ghi")
    private Instant createDate;

    @Schema(description = "Người cập nhật bản ghi")
    private String updateBy;

    @Schema(description = "Ngày cập nhật bản ghi")
    private Instant modifiedDate;

    //Structure: {"role":{uid:{"title":"","org":""}}}

    @Schema(description = "Người tham gia theo vai trò và metadata workflow")
    private Map<String, Map<String, Object>> involves;

    @Builder.Default

    @Schema(description = "Snapshot tham chiếu phục vụ workflow của phiếu kiểm kê")
    private Map<String, Object> workflowConfig = new HashMap<>();

    public void buildConfigWorkflow() {
        if (workflowConfig == null) {
            workflowConfig = new HashMap<>();
        }
        workflowConfig.put("refApp", ApplicationConstants.Application.scm_inv_service.getValue());
        workflowConfig.put("refEntity", ApplicationConstants.EntityType.inv_audit.getValue());
        workflowConfig.put("refType", "AUDIT");
        workflowConfig.put("refId", getId());
    }

    public static InvAuditInvolveResponse of(
            InvAudit inv,
            String warehouseCode,
            String siteCode,
            Map<String, Map<String, Object>> involves
    ) {
        return InvAuditInvolveResponse.builder()
                .id(inv.getId())
                .code(inv.getCode())
                .name(inv.getName())
                .warehouseId(inv.getWarehouseId())
                .locationId(inv.getLocationId())
                .warehouseCode(warehouseCode)
                .siteId(inv.getSiteId())
                .siteCode(siteCode)
                .period(inv.getPeriod())
                .fromDate(inv.getFromDate())
                .toDate(inv.getToDate())
                .updateAudit(inv.getUpdateAudit())
                .purpose(inv.getPurpose())
                .description(inv.getDescription())
                .involves(involves)
                .responsibleId(inv.getResponsibleId())
                .state(inv.getState())
                .status(inv.getStatus())
                .createBy(inv.getCreateBy())
                .createDate(inv.getCreateDate())
                .updateBy(inv.getUpdateBy())
                .modifiedDate(inv.getModifiedDate())
                .build();
    }

}
