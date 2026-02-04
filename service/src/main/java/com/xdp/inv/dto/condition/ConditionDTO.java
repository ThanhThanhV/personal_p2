package com.xdp.inv.dto.condition;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AttributeDataType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.Operator;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Set;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.OPERATOR_ALLOWED;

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
    AttributeDataType dataType;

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

    public Operator getResolvedOperator() {
        Operator op = Operator.from(operator);

        Set<Operator> allowed = OPERATOR_ALLOWED.get(dataType);

        if (allowed == null || !allowed.contains(op)) {
            throw new IllegalArgumentException(
                    "Operator " + operator + " not allowed for dataType " + dataType
            );
        }

        return op;
    }

}
