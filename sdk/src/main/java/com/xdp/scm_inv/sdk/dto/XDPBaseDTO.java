package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
public class XDPBaseDTO {

    @Schema(description = "Mã đối tượng")
    String code;

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID công ty")
    Long companyId;

    @Schema(description = "Phiên bản dữ liệu")
    Long version;

    @Schema(description = "Thời điểm tạo")
    Instant createDate;

    @Schema(description = "Thời điểm cập nhật gần nhất")
    Instant modifiedDate;

    @Schema(description = "Trạng thái dữ liệu")
    Integer status;

    @Schema(description = "Người tạo")
    String createBy;

    @Schema(description = "Người cập nhật gần nhất")
    String updateBy;

    @Builder.Default
    @JsonProperty("isNew")
    @Schema(description = "Đánh dấu đối tượng mới", accessMode = Schema.AccessMode.READ_ONLY)
    boolean isNew = false;

    public void setAuditFields(Long companyId, Instant createDate, String createBy,
                               Instant modifiedDate, String updateBy, Long version, Integer status) {
        this.companyId = companyId;
        this.createDate = createDate;
        this.createBy = createBy;
        this.modifiedDate = modifiedDate;
        this.updateBy = updateBy;
        this.version = version;
        this.status = status;
        this.isNew = false;
    }

    public boolean isNew() {
        return this.isNew;
    }

    public void setNew(boolean isNew) {
        this.isNew = isNew;
    }

}
