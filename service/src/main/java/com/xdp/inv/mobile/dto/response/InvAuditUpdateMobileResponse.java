package com.xdp.inv.mobile.dto.response;

import com.xdp.inv.model.InvAudit;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvAuditUpdateMobileResponse extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã phiếu kiểm kê")
    String code;

    @Schema(description = "Kỳ kiểm kê")
    String period;

    @Schema(description = "ID kho")
    Long warehouseId;

    @Schema(description = "ID vị trí kiểm kê")
    Long locationId;

    @Schema(description = "ID site")
    Long siteId;

    @Schema(description = "Ngày bắt đầu kiểm kê")
    Instant fromDate;

    @Schema(description = "Ngày kết thúc kiểm kê")
    Instant toDate;

    @Schema(description = "Mục đích kiểm kê")
    String purpose;

    @Schema(description = "Nội dung kiểm kê")
    String description;

    @Schema(description = "ID người phụ trách")
    String responsibleId;

    @Schema(description = "Involves")
    Map<String, Map<String, Map<String, Object>>> involves;

    public static InvAuditUpdateMobileResponse of(InvAudit audit, Map<String, Map<String, Map<String, Object>>> involve) {
        return InvAuditUpdateMobileResponse.builder()
                .id(audit.getId())
                .code(audit.getCode())
                .period(audit.getPeriod())
                .warehouseId(audit.getWarehouseId())
                .locationId(audit.getLocationId())
                .siteId(audit.getSiteId())
                .fromDate(audit.getFromDate())
                .toDate(audit.getToDate())
                .purpose(audit.getPurpose())
                .description(audit.getDescription())
                .responsibleId(audit.getResponsibleId())
                .involves(involve)
                .createDate(audit.getCreateDate())
                .modifiedDate(audit.getModifiedDate())
                .updateBy(audit.getUpdateBy())
                .createBy(audit.getCreateBy())
                .status(audit.getStatus())
                .build();
    }


}
