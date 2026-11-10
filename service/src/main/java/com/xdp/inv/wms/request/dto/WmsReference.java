package com.xdp.inv.wms.request.dto;

import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.model.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.HashMap;
import java.util.Map;

/**
 * Standalone Class lưu trữ dữ liệu tham chiếu Master Data (ItemDTO, WarehouseDTO, SiteDTO, Location, Lot)
 * sử dụng dùng chung cho toàn bộ phân hệ WMS (Handlers, Pipelines, Services).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsReference {

    @Builder.Default
    Map<Long, ItemDTO> itemMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemDTO> itemCodeMap = new HashMap<>();

    @Builder.Default
    Map<Long, WarehouseDTO> warehouseMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseDTO> warehouseCodeMap = new HashMap<>();

    @Builder.Default
    Map<Long, SiteDTO> siteMap = new HashMap<>();

    @Builder.Default
    Map<String, SiteDTO> siteCodeMap = new HashMap<>();

    @Builder.Default
    Map<Long, WarehouseLocationDTO> locationMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseLocationDTO> locationCodeMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotMaster> lotMap = new HashMap<>();

    @Builder.Default
    Map<String, LotMaster> lotCodeMap = new HashMap<>();
}
