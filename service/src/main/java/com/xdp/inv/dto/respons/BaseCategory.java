package com.xdp.inv.dto.respons;

import com.xdp.inv.model.Category;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BaseCategory implements Serializable {
    private Long id;
    private String name;
    private String code;
    private Integer status;

    public static BaseCategory of(Category category) {
        return BaseCategory.builder()
                .id(category.getId())
                .code(category.getCode())
                .name(category.getName())
                .status(category.getStatus())
                .build();

    }
}
