package com.xdp.inv.wms.operation.dto;

import com.xdp.inv.model.InvHeader;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Phiếu GI đã được phê duyệt/release và còn số lượng có thể tham chiếu để lập Picking thủ công")
public class WmsPickingSourceHeaderDTO {

    @Schema(description = "ID header của phiếu xuất kho GI", example = "1002390020")
    private Long id;

    @Schema(description = "Mã phiếu xuất kho GI", example = "GI-2027-00001")
    private String code;

    @Schema(description = "Ngày giao dịch của phiếu GI", example = "2027-01-15T08:30:00+07:00")
    private Instant transDate;

    @Schema(description = "Số chứng từ nghiệp vụ nguồn của GI", example = "DO-2027-00010")
    private String documentNo;

    @Schema(description = "Diễn giải của phiếu GI", example = "Xuất hàng giao khách đợt 1")
    private String description;

    @Schema(description = "Trạng thái workflow của GI; nguồn Picking hợp lệ phải được phê duyệt", example = "1")
    private Integer status;

    @Schema(
            description = "Trạng thái vận hành WMS của GI. RELEASED_FOR_PICKING: đã duyệt và còn chờ lấy/ghi sổ; POSTED: đã ghi sổ xuất kho và không còn là nguồn Picking.",
            allowableValues = {"RELEASED_FOR_PICKING", "POSTED"},
            example = "RELEASED_FOR_PICKING"
    )
    private String executionState;

    @Schema(description = "Số transaction line của GI còn remainingToPlan > 0", example = "3")
    private Integer availableLineCount;

    @Schema(description = "Tổng số lượng phải xuất trên các transaction của GI", example = "100.000")
    private BigDecimal issueQuantity;

    @Schema(description = "Tổng số lượng đã được đưa vào các Picking task còn hiệu lực", example = "60.000")
    private BigDecimal plannedQuantity;

    @Schema(description = "Tổng số lượng đã được nhân viên kho thực tế xác nhận lấy trên execution ledger", example = "40.000")
    private BigDecimal pickedQuantity;

    @Schema(description = "Tổng số lượng còn có thể chọn vào Picking mới; bằng max(issueQuantity - plannedQuantity, 0)", example = "40.000")
    private BigDecimal remainingToPlan;

    @Schema(description = "Tổng số lượng GI còn chưa được lấy thực tế; bằng max(issueQuantity - pickedQuantity, 0)", example = "60.000")
    private BigDecimal remainingToPick;

    public static WmsPickingSourceHeaderDTO from(
            InvHeader header,
            int availableLineCount,
            BigDecimal issue,
            BigDecimal planned,
            BigDecimal picked
    ) {
        return WmsPickingSourceHeaderDTO.builder()
                .id(header.getId())
                .code(header.getCode())
                .transDate(header.getTransDate())
                .documentNo(header.getDocumentNo())
                .description(header.getDescription())
                .status(header.getStatus())
                .executionState(header.getWmsGiExecutionState())
                .availableLineCount(availableLineCount)
                .issueQuantity(issue)
                .plannedQuantity(planned)
                .pickedQuantity(picked)
                .remainingToPlan(issue.subtract(planned).max(BigDecimal.ZERO))
                .remainingToPick(issue.subtract(picked).max(BigDecimal.ZERO))
                .build();
    }
}
