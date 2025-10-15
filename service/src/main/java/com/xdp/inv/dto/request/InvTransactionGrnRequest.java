package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionGrnRequest {

    // Loai: HEADER/ITEM
    String type;

    // ID cua HEADER/ITEM
    Long id;

    // So luong
    Double quantity;

    // Don gia
    Double unitCost;

}
