package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TransferItem implements Serializable {

    Long id;
    Double quantity;
    @Builder.Default
    private String type = "UNIT"; // UNIT hoặc PERCENT
}
