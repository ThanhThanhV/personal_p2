package com.xdp.scm_inv.sdk.dto.condition;

import io.swagger.v3.oas.annotations.media.Schema;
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
public class ConditionTreeDTO {

    String logic; // AND | OR

    @Builder.Default
    List<ConditionGroupDTO> groups = new ArrayList<>();

}
