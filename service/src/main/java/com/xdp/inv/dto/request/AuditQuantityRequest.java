package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditQuantityRequest {
    private Long id;
    private Double quantity;
    private String reason;
}
