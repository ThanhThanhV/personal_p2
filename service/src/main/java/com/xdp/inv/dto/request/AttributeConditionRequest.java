package com.xdp.inv.dto.request;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AttributeDataType;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AttributeConditionRequest {

    String code;

    AttributeDataType dataType;

    // FE gui dang mang
    List<String> operators;

    // FE co the gui: 5000 | "abc" | ["10","20"]
    Object defaultValue;

    Boolean multi;

    String categoryCode;

}

