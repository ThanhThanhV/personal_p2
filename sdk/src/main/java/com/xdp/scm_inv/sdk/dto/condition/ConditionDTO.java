package com.xdp.scm_inv.sdk.dto.condition;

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
public class ConditionDTO {

    /**
     * code của attribute (age, color_wine, ...)
     */
    String code;

    /**
     * Kieu du lieu cua attribute
     */
    ConditionConstants.DataType dataType;

    /**
     * Toan tu so sanh
     */
    String operator;

    /**
     * Danh sach gia tri
     * - NUMBER: [1]
     * - STRING IN: ["red", "blue"]
     * - DATE BETWEEN: ["2024-01-01", "2024-12-31"]
     */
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
