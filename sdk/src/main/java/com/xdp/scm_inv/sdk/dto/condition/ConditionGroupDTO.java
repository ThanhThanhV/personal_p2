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
// Contract/SQL danh mục cũ; caller mới dùng DTO điều kiện và API tìm kiếm tại MD.
@Deprecated(forRemoval = true)
public class ConditionGroupDTO {

    String logic; // AND | OR

    @Builder.Default
    List<ConditionLeafDTO> conditions = new ArrayList<>();

}
