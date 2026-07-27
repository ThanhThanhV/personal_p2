package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TenantWmsConfig {

    Long companyId;

    @Schema(description = "Mã phiên bản cấu hình, ví dụ WMS-2027")
    String version;

    @Schema(description = "Thời điểm bắt đầu hiệu lực, inclusive")
    Instant effectiveFrom;

    @Schema(description = "Thời điểm kết thúc hiệu lực, exclusive; null nghĩa là không giới hạn")
    Instant effectiveTo;

    @Builder.Default
    boolean enableRequestPlanning = false;

    @Builder.Default
    boolean enableAllocation = false;

    @Builder.Default
    boolean enableWarehouseLogistics = false;

    @Builder.Default
    String putAwayCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    String pickingCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    @Schema(
            description = "Cách ghi nhận tồn vị trí khi lấy hàng",
            allowableValues = {"CONFIRM_ONLY", "MOVE_TO_STAGING"},
            example = "CONFIRM_ONLY"
    )
    String pickingLocationMode = ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode();

    @Builder.Default
    @Schema(description = "Cho phép GI xuất từng phần", defaultValue = "true")
    boolean allowPartialIssue = true;

    @Builder.Default
    @Schema(description = "Cho phép đóng phần còn lại của REQ-GI", defaultValue = "true")
    boolean allowPartialRequestClose = true;

    @Builder.Default
    @Schema(
            description = "Chính sách xuất vượt yêu cầu",
            allowableValues = {"STRICT", "ALLOW_WITH_APPROVAL"},
            example = "STRICT"
    )
    String overIssuePolicy = ApplicationConstants.WmsOverIssuePolicy.STRICT.getCode();

}
