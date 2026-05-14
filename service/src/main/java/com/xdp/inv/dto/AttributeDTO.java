package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.DataType;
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
public class AttributeDTO extends XDPBaseDTO {

    Long attributeId;

    String code;

    String name;

    DataType dataType;

    List<Object> values;

    @Builder.Default
    boolean suggest = false;

}
