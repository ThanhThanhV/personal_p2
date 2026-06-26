/*
package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.Category;
import com.xdp.scm_inv.sdk.cache.CacheId;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BaseCategory implements CacheId<Long> {

    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;
    @Schema(description = "Tên đối tượng")
    private String name;
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;
    @Schema(description = "ID cấp cha")
    private Long parentId;
    @Schema(description = "Vật tư/hàng hóa loại")
    private String itemType;
    @Schema(description = "Props")
    private Map<String, Object> props;
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;

    public static BaseCategory of(Category category) {
        return BaseCategory.builder()
                .id(category.getId())
                .code(category.getCode())
                .name(category.getName())
                .type(category.getType())
                .itemType(category.getItemType())
                .status(category.getStatus())
                .build();

    }

}
*/
