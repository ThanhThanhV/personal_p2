package com.xdp.scm_inv.sdk.dto.request;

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

    Long siteId;

    @Builder.Default
    List<IDTypeRequest> requests = Collections.emptyList();

    String itemType;

}
