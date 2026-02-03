package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
public class AttributeConditionDTO {

    /**
     * code của attribute (age, color_wine, ...)
     */
    String code;

    /**
     * Kieu du lieu cua attribute
     */
    ApplicationConstants.AttributeDataType dataType;

    /**
     * Toan tu so sanh
     */
    ApplicationConstants.Operator operator;

    /**
     * Danh sach gia tri
     * - NUMBER: [1]
     * - STRING IN: ["red", "blue"]
     * - DATE BETWEEN: ["2024-01-01", "2024-12-31"]
     */
    List<Object> values;

}
