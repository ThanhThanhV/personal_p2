package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class LocationResolved {
    private Long locationId;
    private String warehouse;
    private String zone;
    private String rack;
    private String cell;
}
