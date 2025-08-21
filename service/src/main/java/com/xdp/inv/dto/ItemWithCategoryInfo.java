package com.xdp.inv.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ItemWithCategoryInfo<T> {
    private T item;
    private String code;
    private CategoryInfo categoryInfo;
}
