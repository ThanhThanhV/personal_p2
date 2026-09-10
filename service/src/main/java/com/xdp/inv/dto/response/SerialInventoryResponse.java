package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialInventoryResponse", description = "Vị trí tồn kho hiện tại của một serial")
public class SerialInventoryResponse extends InventoryDimensionDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long serialId;

    @Schema(description = "Trạng thái tồn serial", allowableValues = {"AVAILABLE"}, example = "AVAILABLE")
    String state;

    @Schema(description = "Số lượng của serial; luôn bằng 1", example = "1")
    BigDecimal quantity;

}
