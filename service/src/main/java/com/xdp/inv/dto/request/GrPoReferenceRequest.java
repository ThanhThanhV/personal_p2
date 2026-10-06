package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@Schema(description = "Chon GR tai kho; receiptCode rong/null/# la tao moi")
public class GrPoReferenceRequest {
    @Size(max = 100)
    @Schema(description = "Ma phieu kho de backend xac dinh scope; ma sai tra loi")
    private String receiptCode;
    @Size(max = 100)
    @Schema(description = "Ma GR nguon khi lay dong")
    private String grCode;
    @Size(max = 200)
    private String keyword;
    private Long siteId;
}
