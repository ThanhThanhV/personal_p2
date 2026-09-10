package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "InvTransactionSerialResponse", description = "Một lần serial tham gia giao dịch kho trong lịch sử vòng đời")
public class InvTransactionSerialResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    private Long id;

    @Schema(description = "Mã serial", example = "SN-2026-0001")
    private String serialCode;

    @Schema(description = "Mã chứng từ kho", example = "GI-2026-00001")
    private String invHeaderCode;

    @Schema(description = "Loại giao dịch kho", allowableValues = {"GR", "GI", "TRANSFER"}, example = "GI")
    private String transaction;

    @Schema(description = "Thời điểm giao dịch", example = "2026-09-09T03:30:00Z")
    private Instant transDate;

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    private Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa", example = "PHONE-001")
    private String itemCode;

    @Schema(description = "ID lô nguồn hoặc lô phát sinh giao dịch", example = "201")
    private Long lotId;

    @Schema(description = "Mã lô nguồn hoặc lô phát sinh giao dịch", example = "LOT-A")
    private String lotCode;

    @Schema(description = "ID site nguồn hoặc site phát sinh giao dịch", example = "301")
    private Long siteId;

    @Schema(description = "Mã site nguồn hoặc site phát sinh giao dịch", example = "HN")
    private String siteCode;

    @Schema(description = "ID kho nguồn hoặc kho phát sinh giao dịch", example = "401")
    private Long warehouseId;

    @Schema(description = "Mã kho nguồn hoặc kho phát sinh giao dịch", example = "WH-A")
    private String warehouseCode;

    @Schema(description = "ID vị trí nguồn hoặc vị trí phát sinh giao dịch", example = "501")
    private Long locationId;

    // Cac truong dich chi co gia tri voi giao dich TRANSFER.

    @Schema(description = "ID site đích; chỉ có với TRANSFER", example = "302")
    private Long toSiteId;

    @Schema(description = "Mã site đích; chỉ có với TRANSFER", example = "HCM")
    private String toSiteCode;

    @Schema(description = "ID kho đích; chỉ có với TRANSFER", example = "402")
    private Long toWarehouseId;

    @Schema(description = "Mã kho đích; chỉ có với TRANSFER", example = "WH-B")
    private String toWarehouseCode;

    @Schema(description = "ID vị trí đích; chỉ có với TRANSFER", example = "502")
    private Long toLocationId;

    @Schema(description = "ID lô đích; chỉ có với TRANSFER", example = "202")
    private Long toLotId;

    @Schema(description = "Mã lô đích; chỉ có với TRANSFER", example = "LOT-B")
    private String toLotCode;

    @Schema(description = "ID đầu phiếu kho", example = "7001")
    private Long headerId;

    @Schema(description = "Loại nghiệp vụ chi tiết", example = "GI-RET")
    private String transType;

    @Schema(description = "Mã chứng từ tham chiếu", example = "PO-001")
    private String refCode;

    @Schema(description = "Loại chứng từ tham chiếu", example = "PO")
    private String refType;

    @Schema(description = "Trạng thái lịch sử serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"})
    private String historyState;

    @Schema(description = "Trạng thái đầu phiếu kho", example = "1")
    private Integer headerStatus;
}
