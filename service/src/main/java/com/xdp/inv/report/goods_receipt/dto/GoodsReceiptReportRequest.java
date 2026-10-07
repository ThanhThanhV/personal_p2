package com.xdp.inv.report.goods_receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc bảng kê phiếu nhập; phân trang theo phiếu, không theo dòng vật tư")
public class GoodsReceiptReportRequest {

    @Schema(description = "Từ khóa theo mã/số chứng từ, diễn giải, vật tư, lô hoặc kho")
    private String keyword;

    @Schema(description = "Ngày chứng từ từ, bao gồm giá trị này")
    private Instant fromDocumentDate;

    @Schema(description = "Ngày chứng từ đến, bao gồm giá trị này")
    private Instant toDocumentDate;

    @Schema(description = "Danh sách số chứng từ, đối chiếu inv_header.document_no")
    private List<String> documentNumbers;

    @Schema(description = "Danh sách mã chứng từ, đối chiếu inv_header.code")
    private List<String> documentCodes;

    @Schema(
        description = "Nghiệp vụ nhận kho; mặc định GR, ADJ-IN và TRANSFER",
        example = "[\"GR\",\"ADJ-IN\",\"TRANSFER\"]")
    private List<String> transactions;

    @Schema(description = "Danh sách mã loại giao dịch, đối chiếu inv_header.trans_code")
    private List<String> transactionTypeCodes;

    @Schema(description = "Danh sách ID nhà máy nhận, đối chiếu site_id trên giao dịch")
    private List<Long> siteIds;

    @Schema(description = "Danh sách ID vật tư")
    private List<Long> itemIds;

    @Schema(description = "Danh sách mã vật tư")
    private List<String> itemCodes;

    @Schema(description = "Danh sách ID kho nhập/kho nhận")
    private List<Long> warehouseIds;

    @Schema(description = "Danh sách ID kho xuất khi điều chuyển")
    private List<Long> transferWarehouseIds;

    @Schema(description = "Danh sách ID loại vật tư")
    private List<Long> goodsTypeIds;

    @Schema(description = "Danh sách ID nhóm vật tư")
    private List<Long> goodsGroupIds;

    @Schema(description = "Danh sách đơn vị tính giao dịch")
    private List<String> units;

    @Schema(description = "Danh sách số lô")
    private List<String> lotCodes;

    @Schema(description = "Danh sách TK vật tư; với GR/ADJ-IN là tài khoản Nợ cơ sở")
    private List<String> materialAccounts;

    @Schema(description = "Danh sách TK đối ứng; với GR/ADJ-IN là tài khoản Có cơ sở")
    private List<String> counterpartAccounts;

    @Schema(description = "Lọc trạng thái hủy; null lấy cả hai")
    private Boolean canceled;
}
