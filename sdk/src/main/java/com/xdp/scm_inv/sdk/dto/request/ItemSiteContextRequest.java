package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ItemSiteContextRequest {
    @Schema(description = """
            Các key được hỗ trợ (tất cả tùy chọn, trường nào bỏ trống → lấy tất cả, các trường AND với nhau):
            - itemIds      (List<Long>)   — lọc theo ID vật tư
            - itemCodes    (List<String>) — lọc theo mã vật tư
            - siteIds      (List<Long>)   — lọc theo ID nhà máy (bỏ qua nếu config_type = COMPANY)
            - goodsGroupIds (List<Long>)  — lọc theo nhóm hàng hóa
            - goodsTypeIds  (List<Long>)  — lọc theo loại hàng hóa
            """)
    private Map<String, Object> data;
}
