package com.xdp.inv.dto.condition;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
public class ConditionLeafDTO {

    String code;

    String operator;

    String logic; // AND | OR

    @Builder.Default
    List<Object> values = new ArrayList<>();

}
