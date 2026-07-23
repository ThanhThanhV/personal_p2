package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.StringUtils;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "WMS Execution Task Search Criteria Payload")
public class WmsTaskSearchDTO {

    @Builder.Default
    @Schema(description = "Task type (PUT_AWAY, PICKING, TRANSFER)", example = "PUT_AWAY")
    String taskType = "#";

    @Builder.Default
    @Schema(description = "Task state (NEW, IN_PROGRESS, COMPLETED, CANCELLED)", example = "NEW")
    String state = "#";

    @Builder.Default
    @Schema(description = "Keyword search (by code, refCode, operatorId)", example = "TSK")
    String keyword = "#";

    public String getTaskType() {
        if (StringUtils.isBlank(taskType)) {
            return "#";
        }
        return taskType;
    }

    public String getState() {
        if (StringUtils.isBlank(state)) {
            return "#";
        }
        return state;
    }

    public String getKeyword() {
        if (StringUtils.isBlank(keyword)) {
            return "#";
        }
        return keyword;
    }
}
