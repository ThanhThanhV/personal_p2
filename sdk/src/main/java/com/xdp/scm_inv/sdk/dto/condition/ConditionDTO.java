package com.xdp.scm_inv.sdk.dto.condition;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
// Contract/SQL danh mục cũ; caller mới dùng DTO điều kiện và API tìm kiếm tại MD.
@Deprecated(forRemoval = true)
public class ConditionDTO {

    /**
     * code của attribute (age, color_wine, ...)
     */
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    /**
     * Kieu du lieu cua attribute
     */
    @Schema(description = "Data loại")
    ConditionConstants.DataType dataType;

    /**
     * Toan tu so sanh
     */
    @Schema(description = "Operator")
    String operator;

    /**
     * Danh sach gia tri
     * - NUMBER: [1]
     * - STRING IN: ["red", "blue"]
     * - DATE BETWEEN: ["2024-01-01", "2024-12-31"]
     */
    @Schema(description = "Default value")
    List<Object> defaultValue;

    public ConditionConstants.Operator getResolvedOperator() {
        ConditionConstants.Operator op = ConditionConstants.Operator.from(operator);

        Set<ConditionConstants.Operator> allowed = ConditionConstants.OPERATOR_ALLOWED.get(dataType);

        if (allowed == null || !allowed.contains(op)) {
            throw new IllegalArgumentException(
                    "Operator " + operator + " not allowed for dataType " + dataType
            );
        }

        return op;
    }

}
