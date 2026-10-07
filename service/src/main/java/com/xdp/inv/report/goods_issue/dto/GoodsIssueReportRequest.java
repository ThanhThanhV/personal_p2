package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc bảng kê phiếu xuất; filter detail dùng để chọn header")
public class GoodsIssueReportRequest {
    @Schema(description = "Từ khóa theo chứng từ, diễn giải, vật tư, nhà máy, kho hoặc mã lô")
    private String keyword;

    @Schema(description = "Ngày chứng từ từ, bao gồm giá trị này", example = "2026-08-01T00:00:00Z")
    private Instant fromDocumentDate;

    @Schema(
        description = "Ngày chứng từ đến, bao gồm giá trị này",
        example = "2026-08-31T23:59:59Z")
    private Instant toDocumentDate;

    @Schema(description = "Danh sách số chứng từ, đối chiếu inv_header.document_no")
    private List<String> documentNumbers;

    @Schema(description = "Danh sách mã chứng từ, đối chiếu inv_header.code")
    private List<String> documentCodes;

    @Schema(
        description = "Nhóm nghiệp vụ xuất; mặc định GI, ADJ-OUT và TRANSFER",
        example = "[\"GI\",\"ADJ-OUT\",\"TRANSFER\"]")
    private List<String> transactions;

    @Schema(description = "Danh sách inv_header.trans_code")
    private List<String> transactionTypeCodes;

    @Schema(
        description = "Danh sách inv_header.trans_type",
        example = "[\"GI-OTHER\",\"GI-MATERIAL\"]")
    private List<String> transactionTypes;

    @Schema(description = "Mặc định false; GI-RET là hàng trả lại làm tăng tồn")
    private Boolean includeReturns;

    @Schema(description = "Danh sách ID nhà máy xuất")
    private List<Long> siteIds;

    @Schema(description = "Danh sách ID vật tư")
    private List<Long> itemIds;

    @Schema(description = "Danh sách mã vật tư")
    private List<String> itemCodes;

    @Schema(description = "Danh sách ID kho xuất")
    private List<Long> warehouseIds;

    @Schema(description = "Danh sách ID loại vật tư")
    private List<Long> goodsTypeIds;

    @Schema(description = "Danh sách ID nhóm vật tư")
    private List<Long> goodsGroupIds;

    @Schema(description = "Danh sách đơn vị tính giao dịch")
    private List<String> units;

    @Schema(description = "Danh sách mã lô xuất, đối chiếu lot_master.code")
    private List<String> lotCodes;

    @Schema(description = "Danh sách tài khoản vật tư bên Có")
    private List<String> materialAccounts;

    @Schema(description = "Danh sách tài khoản đối ứng bên Nợ")
    private List<String> counterpartAccounts;

    @Schema(description = "Lọc trạng thái hủy; null lấy cả hai")
    private Boolean canceled;
}
