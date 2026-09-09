package com.xdp.inv.dto.response;

import com.xdp.inv.model.SerialInventory;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "SerialInventoryResponse", description = "Vị trí tồn kho hiện tại của một serial")
public class SerialInventoryResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    private Long serialId;

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    private Long itemId;

    @Schema(description = "ID lô hiện tại; null khi vật tư không quản lý lô", example = "201")
    private Long lotId;

    @Schema(description = "ID site hiện tại", example = "301")
    private Long siteId;

    @Schema(description = "ID kho hiện tại", example = "401")
    private Long warehouseId;

    @Schema(description = "ID vị trí kho hiện tại", example = "501")
    private Long locationId;

    @Schema(description = "Trạng thái tồn serial", allowableValues = {"AVAILABLE"}, example = "AVAILABLE")
    private String state;

    @Schema(description = "Số lượng của serial; luôn bằng 1", example = "1")
    private BigDecimal quantity;

    public static SerialInventoryResponse from(SerialInventory inventory) {
        if (inventory == null || inventory.getId() == null) {
            return SerialInventoryResponse.builder().build();
        }
        return SerialInventoryResponse.builder()
                .id(inventory.getId())
                .companyId(inventory.getCompanyId())
                .version(inventory.getVersion())
                .createDate(inventory.getCreateDate())
                .modifiedDate(inventory.getModifiedDate())
                .status(inventory.getStatus())
                .createBy(inventory.getCreateBy())
                .updateBy(inventory.getUpdateBy())
                .serialId(inventory.getSerialId())
                .itemId(inventory.getItemId())
                .lotId(inventory.getLotId())
                .siteId(inventory.getSiteId())
                .warehouseId(inventory.getWarehouseId())
                .locationId(inventory.getLocationId())
                .state(inventory.getState())
                .quantity(inventory.getQuantity())
                .build();
    }
}
