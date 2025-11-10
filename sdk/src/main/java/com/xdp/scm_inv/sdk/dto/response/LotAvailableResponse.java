package com.xdp.scm_inv.sdk.dto.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAvailableResponse {

    @Builder.Default
    Map<Long, Double> lotAvailableByMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, Double> lotAvailableKeyByMap = new ConcurrentHashMap<>();

}
