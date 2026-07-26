package com.xdp.inv.wms.request.dto;

import com.xdp.inv.wms.request.model.WmsOutboundAmendment;
import com.xdp.inv.wms.request.model.WmsOutboundAmendmentLine;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Phiên bản điều chỉnh của REQ-GI")
public class WmsOutboundAmendmentDTO {

    @Schema(description = "ID phiên bản điều chỉnh")
    Long id;

    @Schema(description = "ID REQ-GI")
    Long requestHeaderId;

    @Schema(description = "Số phiên bản tăng dần trong REQ-GI")
    Integer versionNo;

    @Schema(description = "Lý do đề nghị điều chỉnh")
    String reason;

    @Schema(description = "Trạng thái", allowableValues = {"PENDING", "APPROVED", "REJECTED"})
    String state;

    @Schema(description = "Ghi chú khi duyệt hoặc từ chối")
    String decisionReason;

    @Schema(description = "Người quyết định")
    String decidedBy;

    @Schema(description = "Thời điểm quyết định")
    Instant decidedAt;

    @Schema(description = "Các dòng snapshot trước và sau điều chỉnh")
    List<Line> lines;

    public static WmsOutboundAmendmentDTO from(
            WmsOutboundAmendment amendment,
            List<WmsOutboundAmendmentLine> lines
    ) {
        return WmsOutboundAmendmentDTO.builder()
                .id(amendment.getId())
                .requestHeaderId(amendment.getRequestHeaderId())
                .versionNo(amendment.getVersionNo())
                .reason(amendment.getReason())
                .state(amendment.getState())
                .decisionReason(amendment.getDecisionReason())
                .decidedBy(amendment.getDecidedBy())
                .decidedAt(amendment.getDecidedAt())
                .lines(lines.stream().map(Line::from).toList())
                .build();
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    @Schema(description = "Snapshot một dòng trong phiên bản điều chỉnh")
    public static class Line implements WmsMasterDataLineDTO {

        @Schema(description = "ID dòng amendment")
        Long id;

        @Schema(description = "ID dòng REQ-GI; được gán sau khi duyệt dòng bổ sung")
        Long requestLineId;

        @Schema(description = "ID hàng hóa")
        Long itemId;

        @Schema(description = "Mã hàng hóa")
        String itemCode;

        @Schema(description = "Tên hàng hóa")
        String itemName;

        @Schema(description = "ID site")
        Long siteId;

        @Schema(description = "Mã site")
        String siteCode;

        @Schema(description = "ID kho")
        Long warehouseId;

        @Schema(description = "Mã kho")
        String warehouseCode;

        @Schema(description = "ID vị trí")
        Long locationId;

        @Schema(description = "Mã vị trí")
        String locationCode;

        @Schema(description = "ID lot")
        Long lotId;

        @Schema(description = "Mã lot")
        String lotCode;

        @Schema(description = "Đơn vị tính")
        String unit;

        @Schema(description = "Số lượng trước điều chỉnh")
        BigDecimal oldQuantity;

        @Schema(description = "Số lượng sau điều chỉnh")
        BigDecimal newQuantity;

        @Schema(description = "Chênh lệch = mới - cũ")
        BigDecimal deltaQuantity;

        @Schema(description = "Ghi chú dòng")
        String description;

        private static Line from(WmsOutboundAmendmentLine line) {
            return Line.builder()
                    .id(line.getId())
                    .requestLineId(line.getRequestLineId())
                    .itemId(line.getItemId())
                    .siteId(line.getSiteId())
                    .warehouseId(line.getWarehouseId())
                    .locationId(line.getLocationId())
                    .lotId(line.getLotId())
                    .unit(line.getUnit())
                    .oldQuantity(line.getOldQuantity())
                    .newQuantity(line.getNewQuantity())
                    .deltaQuantity(line.getDeltaQuantity())
                    .description(line.getDescription())
                    .build();
        }
    }
}
