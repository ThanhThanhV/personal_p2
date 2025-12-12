package com.xdp.inv.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Request DTO cho việc điều chỉnh lot
 */
@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransferRequest {

    Long target;

    List<TransferItem> sources;

    String priceMethod;

}
