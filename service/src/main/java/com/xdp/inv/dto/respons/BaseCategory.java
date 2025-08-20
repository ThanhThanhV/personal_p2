package com.xdp.inv.dto.respons;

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
}
