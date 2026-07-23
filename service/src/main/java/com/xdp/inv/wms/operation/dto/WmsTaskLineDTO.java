package com.xdp.inv.wms.operation.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS Warehouse Execution Task Line Detail")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskLineDTO extends XDPBaseDTO {

    @Schema(description = "Line ID", example = "1002300100")
    Long id;

    Long siteId;

    String siteCode;

    Long warehouseId;

    String warehouseCode;

    @Schema(description = "Parent Task ID", example = "1002300099")
    Long taskId;

    @Schema(description = "Item/Material Code", example = "ITEM-PLASTIC-PP")
    String itemCode;

    @Schema(description = "Item/Material Name", example = "Hạt nhựa PP nguyên sinh")
    String itemName;

    @Schema(description = "Lot code", example = "LOT2026-PP-01")
    String lotCode;

    @Schema(description = "Source location code (where to pick from)", example = "LOC-RECEIVING")
    String fromLocationCode;

    @Schema(description = "Target location code (where to put away to)", example = "LOC-ZONE-A-RACK-01")
    String toLocationCode;

    @Schema(description = "Planned quantity", example = "100.00")
    BigDecimal quantity;

    @Schema(description = "Actual executed quantity", example = "80.00")
    BigDecimal executedQuantity;

    @Schema(description = "Unit of measure", example = "KG")
    String unit;

    @Schema(description = "Reference type (e.g. REQ-GR, GR, PO)", example = "REQ-GR")
    String refType;

    @Schema(description = "Reference header code", example = "REQ-GR-2026-0001")
    String refHeaderCode;

    @Schema(description = "Reference detail line ID", example = "1002300099")
    Long refId;

    @Schema(description = "Line status (NEW, COMPLETED, CANCELLED)", example = "NEW")
    String state;
}
