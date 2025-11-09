package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InfoResponse {

    @Builder.Default
    boolean error = false;

    @Builder.Default
    Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();

}
