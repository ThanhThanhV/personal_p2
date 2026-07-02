package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.List;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class SiteRequest {

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Builder.Default
    List<IDTypeRequest> requests = Collections.emptyList();

    @Schema(description = "Vật tư/hàng hóa loại")
    String itemType;

}
