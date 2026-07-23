package com.xdp.inv.wms.request.dto;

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
@Schema(description = "WMS Planning Request Search Payload")
public class WmsRequestSearch {

    @Builder.Default
    @Schema(description = "Keyword search (code, supplier, description)", example = "REQ")
    String keyword = "#";

    @Builder.Default
    @Schema(description = "Request type (REQ-GR, REQ-GI, REQ-TRN)", example = "REQ-GR")
    String type = "#";

    @Builder.Default
    @Schema(description = "Workflow status (1: APPROVED, 2: PENDING, etc.)", example = "2")
    Integer status = -1;

    @Builder.Default
    @Schema(description = "Inbound request mode filter (FE: 1=DIRECT, 2=PO; text DIRECT/PO also accepted)", example = "2")
    String mode = "#";

    public String getKeyword() {
        if (StringUtils.isBlank(keyword)) {
            return "#";
        }
        return keyword;
    }

    public String getType() {
        if (StringUtils.isBlank(type)) {
            return "#";
        }
        return type;
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

    public String getMode() {
        if (StringUtils.isBlank(mode)) {
            return "#";
        }
        return mode;
    }

}
