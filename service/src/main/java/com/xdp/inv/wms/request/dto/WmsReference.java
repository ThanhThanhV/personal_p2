package com.xdp.inv.wms.request.dto;

import com.xdp.inv.model.*;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.HashMap;
import java.util.Map;

/**
 * Standalone Class lưu trữ dữ liệu tham chiếu Master Data (Item, Warehouse, Site, Location, Lot)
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
    Map<Long, WarehouseLocation> locationMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseLocation> locationCodeMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotMaster> lotMap = new HashMap<>();

    @Builder.Default
    Map<String, LotMaster> lotCodeMap = new HashMap<>();
}
