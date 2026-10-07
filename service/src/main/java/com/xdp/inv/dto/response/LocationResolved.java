package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @deprecated Location mapping used only by legacy reports scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Data
@AllArgsConstructor
@NoArgsConstructor
public class LocationResolved {
    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    private String locationCode;

    @Schema(description = "Kho")
    private String warehouse;

    @Schema(description = "Zone")
    private String zone;

    @Schema(description = "Rack")
    private String rack;

    @Schema(description = "Cell")
    private String cell;

}
