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
    private String keyword;
    private Instant fromDocumentDate;
    private Instant toDocumentDate;
    private List<String> documentNumbers;
    private List<String> documentCodes;
    @Schema(description = "Nhóm nghiệp vụ, mặc định GI và ADJ-OUT")
    private List<String> transactions;
    @Schema(description = "Danh sách inv_header.trans_code")
    private List<String> transactionTypeCodes;
    @Schema(description = "Danh sách inv_header.trans_type, ví dụ GI-SO, GI-MATERIAL")
    private List<String> transactionTypes;
    @Schema(description = "Mặc định false; GI-RET là hàng trả lại làm tăng tồn")
    private Boolean includeReturns;
    private List<Long> siteIds;
    private List<Long> itemIds;
    private List<String> itemCodes;
    private List<Long> warehouseIds;
    private List<Long> goodsTypeIds;
    private List<Long> goodsGroupIds;
    private List<String> units;
    private List<String> lotCodes;
    @Schema(description = "Tài khoản vật tư bên CREDIT")
    private List<String> materialAccounts;
    @Schema(description = "Tài khoản đối ứng bên DEBIT")
    private List<String> counterpartAccounts;
    private Boolean canceled;
}
