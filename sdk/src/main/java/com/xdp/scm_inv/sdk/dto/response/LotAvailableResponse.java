package com.xdp.scm_inv.sdk.dto.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.Map;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAvailableResponse {

    @Builder.Default
    Map<Long, Double> lotAvailableByMap = Collections.emptyMap();

    @Builder.Default
    Map<String, Double> lotAvailableKeyByMap = Collections.emptyMap();

}
