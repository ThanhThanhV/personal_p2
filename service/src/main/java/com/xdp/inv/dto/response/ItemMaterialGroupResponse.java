package com.xdp.inv.dto.response;

import lombok.*;

import java.util.List;

/**
 * Bảng chính: 1 hàng hóa (itemId) có nhiều nguyên vật liệu (materials).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemMaterialGroupResponse {

    private Long itemId;
    private String itemCode;
    private String itemName;
    private String itemUnit;

    private List<ItemMaterialLineResponse> materials;

}
