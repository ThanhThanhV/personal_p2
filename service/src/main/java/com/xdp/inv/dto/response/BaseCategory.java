/*
package com.xdp.inv.dto.response;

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

    private Long id;
    private String code;
    private String name;
    private String type;
    private Long parentId;
    private String itemType;
    private Map<String, Object> props;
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
