package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InfoResponse {

    @Builder.Default
    @Schema(description = "Error")
    boolean error = false;

    @Builder.Default
    Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();

}
