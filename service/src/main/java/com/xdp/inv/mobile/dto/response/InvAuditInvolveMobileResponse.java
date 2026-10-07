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
public class InvAuditInvolveMobileResponse extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã phiếu kiểm kê")
    String code;

    @Schema(description = "Kỳ kiểm kê")
    String period;

    @Schema(description = "Ngày bắt đầu kiểm kê")
    Instant fromDate;

    @Schema(description = "Ngày kết thúc kiểm kê")
    Instant toDate;

    @Schema(description = "Nội dung kiểm kê")
    String description;

    @Schema(description = "ID kho")
    Long warehouseId;

    @Schema(description = "ID site")
    Long siteId;

    @Schema(description = "Mục đích kiểm kê")
    String purpose;

    @Schema(description = "ID người phụ trách")
    String responsibleId;

    @Schema(description = "Danh sách đối tượng liên quan")
    Map<String, Map<String, Object>> involves;

    public static InvAuditInvolveMobileResponse of(
            InvAudit inv,
            Map<String, Map<String, Object>> involves
    ) {
        return InvAuditInvolveMobileResponse.builder()
                .id(inv.getId())
                .code(inv.getCode())
                .period(inv.getPeriod())
                .fromDate(inv.getFromDate())
                .toDate(inv.getToDate())
                .description(inv.getDescription())
                .warehouseId(inv.getWarehouseId())
                .siteId(inv.getSiteId())
                .purpose(inv.getPurpose())
                .responsibleId(inv.getResponsibleId())
                .involves(involves)

                // XDPBaseDTO
                .createDate(inv.getCreateDate())
                .modifiedDate(inv.getModifiedDate())
                .version(inv.getVersion())
                .status(inv.getStatus())
                .companyId(inv.getCompanyId())
                .createBy(inv.getCreateBy())
                .updateBy(inv.getUpdateBy())
                .build();
    }
}
