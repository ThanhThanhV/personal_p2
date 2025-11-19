package com.xdp.inv.dto.request;


import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

@Data
@AllArgsConstructor
@Builder
public class UpdateItemCostRequest {

    public Long itemId;
    public Double lastCost;
    public Double standardCost;


}
