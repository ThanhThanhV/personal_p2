package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Đề nghị tạo phiên bản điều chỉnh cho REQ-GI đã duyệt")
public class WmsOutboundAmendmentRequest {

    @Schema(
            description = "Lý do điều chỉnh",
            example = "Khách hàng tăng thêm nhu cầu giao hàng",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String reason;

    @Schema(
            description = "Các dòng cần đổi số lượng hoặc bổ sung mới",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    List<Line> lines;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    @Schema(description = "Chi tiết thay đổi một dòng REQ-GI")
    public static class Line {

        @Schema(
                description = "ID dòng hiện tại; để trống khi bổ sung dòng mới",
                example = "1002300101"
        )
        Long requestLineId;

        @Schema(description = "ID hàng hóa, bắt buộc với dòng mới", example = "10001")
        Long itemId;

        @Schema(description = "ID site, bắt buộc với dòng mới", example = "20001")
        Long siteId;

        @Schema(description = "ID kho, bắt buộc với dòng mới", example = "30001")
        Long warehouseId;

        @Schema(description = "ID vị trí hoạch định nếu có", example = "40001")
        Long locationId;

        @Schema(description = "ID lot hoạch định nếu có", example = "50001")
        Long lotId;

        @Schema(description = "Đơn vị tính, bắt buộc với dòng mới", example = "EA")
        String unit;

        @Schema(
                description = "Tổng số lượng mới mong muốn của dòng",
                example = "120",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        BigDecimal newQuantity;

        @Schema(description = "Ghi chú riêng của dòng")
        String description;
    }
}
