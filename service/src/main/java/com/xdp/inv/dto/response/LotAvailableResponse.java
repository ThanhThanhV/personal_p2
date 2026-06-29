package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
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
    Map<String, Double> lotAvailableByMap = Collections.emptyMap();

    @Builder.Default
    Map<String, Double> lotAvailableKeyByMap = Collections.emptyMap();

}
