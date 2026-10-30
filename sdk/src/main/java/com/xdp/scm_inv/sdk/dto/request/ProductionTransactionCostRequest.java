package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** Giá theo đơn vị quantity của inv_transaction, không phải đơn vị cơ sở base_quantity. */
@Data
@Schema(description = "Đối chiếu refId và LSX nếu có; refType tùy chọn, bỏ trống sẽ tự tìm loại nguồn đã lưu. "
        + "Các dòng tách lô cùng tham chiếu nhận cùng giá; "
        + "không thay đổi metadata LSX hoặc tham chiếu đã lưu.")
public class ProductionTransactionCostRequest {

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @Digits(integer = 32, fraction = 6)
    @Schema(description = "Đơn giá dương theo unit của dòng; tối đa 6 chữ số thập phân. "
            + "Thành tiền = quantity × unitCost, làm tròn HALF_UP đến 6 số.", example = "1997")
    private BigDecimal unitCost;

    @NotNull
    @Positive
    @Schema(description = "ID dòng nguồn, đối chiếu inv_transaction.ref_id", example = "699684164326400")
    private Long refId;

    @Size(max = 50)
    @Schema(description = "Loại nguồn tùy chọn, đối chiếu inv_transaction.ref_type. Không truyền, null hoặc rỗng: "
            + "tự tìm theo refId, phiếu và LSX nếu có; nhiều loại nguồn phù hợp thì từ chối, cần truyền rõ refType. "
            + "Loại nguồn trên dòng NULL/rỗng thì lấy inv_header.ref_type để đối chiếu, không lưu lại metadata. "
            + "Nếu cả dòng/header đều thiếu thì tìm theo phiếu/refId/LSX khi không có loại nguồn khác "
            + "gây nhập nhằng. Loại đã lưu khác loại truyền rõ vẫn không khớp. Không sửa metadata nguồn.",
            example = "MRP-INV-REQ",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private String refType;

    @Positive
    @Schema(description = "ID LSX tùy chọn, có thể null. Nếu truyền thì thu hẹp theo dòng; "
            + "fallback header khi dòng thiếu.",
            example = "699681553261568", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private Long prdOrdId;

    @Size(max = 50)
    @Schema(description = "Mã LSX tùy chọn, có thể null; không gọi MRP để resolve hoặc đổi mã.",
            example = "PRD-ORD-2026-10-000011-01", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private String prdOrdCode;
}
