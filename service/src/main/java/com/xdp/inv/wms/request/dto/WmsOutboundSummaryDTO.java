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
@Schema(description = "Báo cáo đối soát vòng đời một yêu cầu xuất kho")
public class WmsOutboundSummaryDTO {

    @Schema(description = "ID REQ-GI")
    Long requestId;

    @Schema(description = "Mã REQ-GI")
    String requestCode;

    @Schema(description = "Trạng thái vòng đời REQ-GI")
    String requestState;

    @Schema(description = "Tổng số lượng yêu cầu")
    BigDecimal requestedQuantity;

    @Schema(description = "Tổng số lượng đã giữ trên allocation REQ-GI")
    BigDecimal reservedQuantity;

    @Schema(description = "Tổng số lượng GI đã claim")
    BigDecimal claimedQuantity;

    @Schema(description = "Tổng số lượng đã lấy")
    BigDecimal pickedQuantity;

    @Schema(description = "Tổng số lượng đã xuất thực tế")
    BigDecimal issuedQuantity;

    @Schema(description = "Số lượng còn có thể được GI claim")
    BigDecimal remainingToClaim;

    @Schema(description = "Số lượng còn phải xuất theo yêu cầu")
    BigDecimal remainingToIssue;

    @Schema(description = "Tổng chênh lệch đã ghi nhận")
    BigDecimal varianceQuantity;

    @Schema(description = "Đối soát chi tiết theo dòng yêu cầu")
    List<Line> lines;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    @Schema(description = "Đối soát một dòng REQ-GI")
    public static class Line implements WmsMasterDataLineDTO {

        @Schema(description = "ID dòng REQ-GI")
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

        @Schema(description = "Số lượng yêu cầu")
        BigDecimal requestedQuantity;

        @Schema(description = "Số lượng giữ")
        BigDecimal reservedQuantity;

        @Schema(description = "Số lượng claim")
        BigDecimal claimedQuantity;

        @Schema(description = "Số lượng đã lấy")
        BigDecimal pickedQuantity;

        @Schema(description = "Số lượng đã xuất")
        BigDecimal issuedQuantity;

        @Schema(description = "Số lượng còn claim được")
        BigDecimal remainingToClaim;

        @Schema(description = "Số lượng còn phải xuất")
        BigDecimal remainingToIssue;

        @Schema(description = "Chênh lệch của dòng")
        BigDecimal varianceQuantity;

        @Schema(description = "Các lần GI nhận dòng yêu cầu")
        List<Fulfillment> fulfillments;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    @Schema(description = "Đối soát một fulfillment REQ-GI/GI")
    public static class Fulfillment {

        @Schema(description = "ID fulfillment")
        Long fulfillmentId;

        @Schema(description = "ID phiếu GI")
        Long giHeaderId;

        @Schema(description = "ID dòng GI")
        Long giTransactionId;

        @Schema(description = "Số lượng claim hiện tại")
        BigDecimal claimedQuantity;

        @Schema(description = "Số lượng đã lấy")
        BigDecimal pickedQuantity;

        @Schema(description = "Số lượng đã xuất")
        BigDecimal issuedQuantity;

        @Schema(description = "Số lượng chênh lệch")
        BigDecimal varianceQuantity;

        @Schema(description = "Trạng thái duyệt chênh lệch")
        String varianceState;

        @Schema(description = "Lý do chênh lệch")
        String varianceReason;

        @Schema(description = "Trạng thái fulfillment")
        String state;
    }
}
