package com.xdp.scm_inv.sdk.dto.request;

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

    String requestedBy;

    Long rootId;

//    Long processInstanceId;

    String state;

}
