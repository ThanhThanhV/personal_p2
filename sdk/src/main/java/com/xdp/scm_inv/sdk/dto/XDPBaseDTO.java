package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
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

    String code;

    Long id;

    Long companyId;

    Long version;

    Instant createDate;

    Instant modifiedDate;

    Integer status;

    String createBy;

    String updateBy;

    @Builder.Default
    @JsonProperty("isNew")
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
