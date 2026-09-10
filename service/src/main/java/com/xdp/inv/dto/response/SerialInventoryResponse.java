package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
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
public class SerialInventoryResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long serialId;

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa", example = "PHONE-001")
    String itemCode;

    @Schema(description = "Tên vật tư/hàng hóa", example = "Điện thoại A")
    String itemName;

    @Schema(description = "ID lô hiện tại; null khi vật tư không quản lý lô", example = "201")
    Long lotId;

    @Schema(description = "Mã lô hiện tại", example = "LOT-2026-001")
    String lotCode;

    @Schema(description = "ID site hiện tại", example = "301")
    Long siteId;

    @Schema(description = "Mã site hiện tại", example = "HN")
    String siteCode;

    @Schema(description = "Tên site hiện tại", example = "Chi nhánh Hà Nội")
    String siteName;

    @Schema(description = "ID kho hiện tại", example = "401")
    Long warehouseId;

    @Schema(description = "Mã kho hiện tại", example = "WH-HN-01")
    String warehouseCode;

    @Schema(description = "Tên kho hiện tại", example = "Kho Hà Nội")
    String warehouseName;

    @Schema(description = "ID vị trí kho hiện tại", example = "501")
    Long locationId;

    @Schema(description = "Mã vị trí kho hiện tại", example = "A-01-01")
    String locationCode;

    @Schema(description = "Tên vị trí kho hiện tại", example = "Kệ A - Tầng 01")
    String locationName;

    @Schema(description = "Trạng thái tồn serial", allowableValues = {"AVAILABLE"}, example = "AVAILABLE")
    String state;

    @Schema(description = "Số lượng của serial; luôn bằng 1", example = "1")
    BigDecimal quantity;

}
