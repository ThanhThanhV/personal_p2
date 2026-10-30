package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** Giá theo đơn vị quantity của inv_transaction, không phải đơn vị cơ sở base_quantity. */
@Data
@Schema(description = "Đối chiếu refId + refType và LSX nếu có. Các dòng tách lô cùng tham chiếu nhận cùng giá; "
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

    @NotBlank
    @Size(max = 50)
    @Schema(description = "Loại dòng nguồn, đối chiếu inv_transaction.ref_type", example = "MRP-INV-REQ")
    private String refType;

    @Positive
    @Schema(description = "ID LSX để thu hẹp dòng nguồn; dòng legacy thiếu thì đối chiếu header",
            example = "699681553261568")
    private Long prdOrdId;

    @Size(max = 50)
    @Schema(description = "Mã LSX snapshot để đối chiếu; không gọi MRP để resolve hoặc đổi mã",
            example = "PRD-ORD-2026-10-000011-01")
    private String prdOrdCode;
}
