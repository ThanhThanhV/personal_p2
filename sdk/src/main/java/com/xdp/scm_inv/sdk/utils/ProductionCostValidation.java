package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.utils.BusinessState;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Mã lỗi ổn định dành riêng cho contract bổ sung giá GR-PROD. */
@Getter
@RequiredArgsConstructor
public enum ProductionCostValidation implements BusinessState {
    INVALID_REQUEST("PROD_COST_001", "production_cost.invalid_request"),
    LIMIT_EXCEEDED("PROD_COST_002", "production_cost.limit_exceeded"),
    HEADER_NOT_FOUND("PROD_COST_003", "production_cost.header_not_found"),
    HEADER_INVALID("PROD_COST_004", "production_cost.header_invalid"),
    LINE_NOT_FOUND("PROD_COST_005", "production_cost.line_not_found"),
    DUPLICATE_LINE("PROD_COST_006", "production_cost.duplicate_line"),
    ALREADY_PRICED("PROD_COST_007", "production_cost.already_priced"),
    QUANTITY_INVALID("PROD_COST_008", "production_cost.quantity_invalid"),
    CONCURRENT_CHANGE("PROD_COST_009", "production_cost.concurrent_change"),
    AMOUNT_OVERFLOW("PROD_COST_010", "production_cost.amount_overflow"),
    DATABASE_FAILED("PROD_COST_011", "production_cost.database_failed"),
    REFERENCE_AMBIGUOUS("PROD_COST_012", "production_cost.reference_ambiguous"),
    ACCOUNTING_INVALID("PROD_COST_013", "production_cost.accounting_invalid"),
    BATCH_INVALID("PROD_COST_014", "production_cost.batch_invalid");

    private final String code;
    private final String msg;

    @Override
    public String getTitle() {
        return "production_cost.error_title";
    }
}
