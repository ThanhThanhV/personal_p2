package com.xdp.inv.wms.request.dto;

import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Vị trí vật lý còn hàng để Web phân bổ và Mobile thực hiện Picking")
public class WmsPickingLocationOptionDTO {

    @Schema(description = "ID vị trí vật lý cần lấy hàng", example = "50001")
    private Long fromLocationId;

    @Schema(description = "Mã vị trí vật lý cần lấy hàng", example = "A-01-02")
    private String fromLocationCode;

    @Schema(description = "Tên vị trí vật lý cần lấy hàng", example = "Kệ A - tầng 01 - ô 02")
    private String fromLocationName;

    @Schema(description = "Loại vị trí vật lý", example = "STORAGE")
    private String locationType;

    @Schema(description = "ID lô đang nằm tại vị trí", example = "40001")
    private Long lotId;

    @Schema(description = "Nguồn tồn backend đã xác định",
            allowableValues = {"ITEM_LOCATION", "OFFICIAL_STOCK"})
    private String stockSource;

    @Schema(description = "Mã lô đang nằm tại vị trí", example = "LOT-2026-001")
    private String lotCode;

    @Schema(description = "Mã quét lô vật lý tại vị trí", example = "PL-LOT_001-A")
    private String locationLotCode;

    @Schema(description = "Tồn vật lý ghi nhận tại vị trí", example = "40.000")
    private BigDecimal onHand;

    @Schema(description = "Lượng còn có thể lập Picking sau khi trừ các kế hoạch/lượng đã lấy chưa xuất", example = "35.000")
    private BigDecimal physicalAvailable;

    @Schema(description = "Lượng backend gợi ý lấy từ vị trí này", example = "35.000")
    private BigDecimal suggestedQuantity;

    public static WmsPickingLocationOptionDTO from(
            ItemLocation stock,
            WarehouseLocationDTO location,
            LotMaster lot,
            BigDecimal physicalAvailable,
            BigDecimal suggestedQuantity
    ) {
        return WmsPickingLocationOptionDTO.builder()
                .fromLocationId(stock.getLocationId())
                .fromLocationCode(location != null ? location.getCode() : null)
                .fromLocationName(location != null ? location.getName() : null)
                .locationType(stock.getLocationType())
                .lotId(stock.getLotId())
                .lotCode(lot != null ? lot.getCode() : null)
                .locationLotCode(stock.getLocationLotCode())
                .onHand(stock.getOnHand() != null ? stock.getOnHand() : BigDecimal.ZERO)
                .physicalAvailable(physicalAvailable)
                .suggestedQuantity(suggestedQuantity)
                .build();
    }

    public static WmsPickingLocationOptionDTO from(
            Long locationId,
            String locationType,
            Long lotId,
            String locationLotCode,
            BigDecimal onHand,
            WarehouseLocationDTO location,
            LotMaster lot,
            BigDecimal physicalAvailable,
            BigDecimal suggestedQuantity
    ) {
        return WmsPickingLocationOptionDTO.builder()
                .fromLocationId(locationId)
                .fromLocationCode(location != null ? location.getCode() : null)
                .fromLocationName(location != null ? location.getName() : null)
                .locationType(locationType)
                .lotId(lotId)
                .lotCode(lot != null ? lot.getCode() : null)
                .locationLotCode(locationLotCode)
                .onHand(onHand != null ? onHand : BigDecimal.ZERO)
                .physicalAvailable(physicalAvailable)
                .suggestedQuantity(suggestedQuantity)
                .build();
    }
}
