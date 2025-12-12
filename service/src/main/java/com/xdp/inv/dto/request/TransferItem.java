package com.xdp.inv.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransferItem implements Serializable {

    Long id;

    Double quantity;

    @Builder.Default
    String type = "UNIT"; // UNIT hoac PERCENT

}
