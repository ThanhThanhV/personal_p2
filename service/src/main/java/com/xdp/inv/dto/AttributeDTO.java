package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "ID attribute")
    Long attributeId;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Data loại")
    DataType dataType;

    @Schema(description = "Values")
    List<Object> values;

    @Builder.Default
    @Schema(description = "Suggest")
    boolean suggest = false;

}
