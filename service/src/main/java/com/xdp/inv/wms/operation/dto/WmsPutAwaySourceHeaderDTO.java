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
@Schema(description = "Phiếu nhập kho còn giao dịch có thể dùng để tạo tác vụ cất hàng")
public class WmsPutAwaySourceHeaderDTO {

    /** Tạo dữ liệu phiếu nhập kho còn khả dụng để màn hình cất hàng tham chiếu. */
    public static WmsPutAwaySourceHeaderDTO from(
            InvHeader header,
            int availableLineCount,
            BigDecimal receivedQuantity,
            BigDecimal allocatedQuantity,
            BigDecimal availableQuantity
    ) {
        return WmsPutAwaySourceHeaderDTO.builder()
                .id(header.getId())
                .code(header.getCode())
                .transDate(header.getTransDate())
                .documentNo(header.getDocumentNo())
                .description(header.getDescription())
                .status(header.getStatus())
                .availableLineCount(availableLineCount)
                .receivedQuantity(receivedQuantity)
                .allocatedQuantity(allocatedQuantity)
                .availableQuantity(availableQuantity)
                .build();
    }

    @Schema(description = "ID phiếu nhập kho", example = "1002390020")
    private Long id;

    @Schema(description = "Mã phiếu nhập kho", example = "GR-2026-00001")
    private String code;

    @Schema(description = "Ngày giao dịch nhập kho")
    private Instant transDate;

    @Schema(description = "Số chứng từ nguồn", example = "PO-2026-00010")
    private String documentNo;

    @Schema(description = "Diễn giải phiếu nhập kho")
    private String description;

    @Schema(description = "Trạng thái phiếu nhập kho", example = "1")
    private Integer status;

    @Schema(description = "Số dòng giao dịch còn có thể cất hàng", example = "3")
    private Integer availableLineCount;

    @Schema(description = "Tổng số lượng đã nhập kho", example = "100.000")
    private BigDecimal receivedQuantity;

    @Schema(description = "Tổng số lượng đã được lấy vào tác vụ cất hàng còn hiệu lực", example = "40.000")
    private BigDecimal allocatedQuantity;

    @Schema(description = "Tổng số lượng còn có thể tạo tác vụ cất hàng", example = "60.000")
    private BigDecimal availableQuantity;
}
