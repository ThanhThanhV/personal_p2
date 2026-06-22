package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WorkflowRequest {

    @Schema(description = "Requested by")
    String requestedBy;

    @Schema(description = "ID root")
    Long rootId;

//    Long processInstanceId;

    @Schema(description = "Trạng thái xử lý")
    String state;

}
