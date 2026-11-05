package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Deprecated(forRemoval = true)
public class WarehouseRequest {

    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;
    @Schema(description = "Tên đối tượng")
    private String name;
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "Mô tả / Ghi chú")
    private String description;
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;
    @Builder.Default
    @Schema(description = "ID cấp cha")
    private Long parentId = 0L;

    // Dimension fields
    @Schema(description = "Length")
    private Double length;
    @Schema(description = "Width")
    private Double width;
    @Schema(description = "Height")
    private Double height;
    @Schema(description = "Dimension unit")
    private String dimensionUnit;

    // Capacity fields
    @Schema(description = "Max weight")
    private Double maxWeight;
    @Schema(description = "Weight unit")
    private String weightUnit;
    @Schema(description = "Max volume")
    private Double maxVolume;
    @Schema(description = "Volume unit")
    private String volumeUnit;
    @Schema(description = "Max items")
    private Integer maxItems;

    // Location information
    @Schema(description = "Location")
    private Map<String, Object> location;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}