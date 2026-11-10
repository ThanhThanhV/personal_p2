package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.md.sdk.dto.ItemExportDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

/** Giữ các trường hàng hóa và exchanges của MD, bổ sung số dư thuộc Inventory. */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Gợi ý hàng hóa MD kèm tồn trong đúng scope Site/Kho/Vị trí đã chọn")
public class ItemWarehouseSuggestionDTO extends ItemExportDTO {

    private Long siteId;

    private Map<String, Object> site;

    private Map<Long, BigDecimal> warehouses;

    private Map<Long, BigDecimal> locations;

    private BigDecimal onHand;

    private BigDecimal allocated;

    private BigDecimal available;

    @Schema(description = "WAREHOUSE là tồn chính thức; LOCATION là tồn vật lý WMS, hai nguồn không cộng lẫn")
    private String stockSource;
}
