package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload DTO for creating or updating WMS Execution Task")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskRequest {

    @Schema(description = "Task Header DTO")
    WmsTaskDTO header;

    @Schema(description = "Task Detail Line DTOs")
    List<WmsTaskDetailDTO> details;

    @Schema(description = "List of line IDs to delete during update")
    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    @Schema(description = "Cờ điều khiển ném lỗi ngay (true) hay gom báo lỗi theo dòng (false)")
    @Builder.Default
    Boolean showError = true;

}
