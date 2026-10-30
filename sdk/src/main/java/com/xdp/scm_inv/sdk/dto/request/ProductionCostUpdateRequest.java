package com.xdp.scm_inv.sdk.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** Contract bổ sung giá thành cho phiếu nhập sản xuất đã duyệt; không ghi lại số lượng hoặc tính WAC. */
@Data
@Schema(description = "Chọn phiếu bằng ít nhất một mã phiếu/ID LSX/mã LSX. Các selector cùng truyền kết hợp AND; "
        + "một LSX có thể chọn nhiều phiếu. LSX đọc ở dòng, fallback trường header legacy khi dòng thiếu.")
public class ProductionCostUpdateRequest {

    public static final int MAX_REQUESTS = 100;
    public static final int MAX_TRANSACTIONS = 1000;

    @Size(max = 50)
    @Schema(description = "Mã inv_header.code", example = "GR-PROD_20261030_00001")
    private String invHeaderCode;

    @Positive
    @Schema(description = "ID lệnh sản xuất; fallback inv_header.production_order_id với dữ liệu cũ",
            example = "699681553261568")
    private Long productionOrderId;

    @Size(max = 50)
    @Schema(description = "Mã LSX snapshot; fallback inv_header.production_order_code với dữ liệu cũ",
            example = "PRD-ORD-2026-10-000011-01")
    private String productionOrderCode;

    @Valid
    @NotEmpty
    @Size(max = MAX_TRANSACTIONS)
    @Schema(description = "Giá theo dòng nguồn. Tổng số dòng của cả request tối đa 1000.")
    private List<@NotNull @Valid ProductionTransactionCostRequest> transactions;

    @JsonIgnore
    @AssertTrue(message = "{production_cost.selector_required}")
    public boolean isSelectorPresent() {
        return hasText(invHeaderCode) || productionOrderId != null || hasText(productionOrderCode);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
