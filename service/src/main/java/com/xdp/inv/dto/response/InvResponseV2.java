package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.model.InvHeader;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvResponseV2 {
    InvHeader header;
    List<ItemTransactionResponse> items;
}
