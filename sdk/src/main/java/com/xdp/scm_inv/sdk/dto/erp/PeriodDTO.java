package com.xdp.scm_inv.sdk.dto.erp;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PeriodDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "Ngày")
    Instant date;

    @Schema(description = "Start ngày")
    Instant startDate;

    @Schema(description = "End ngày")
    Instant endDate;

    @Builder.Default
    @Schema(description = "Open")
    boolean open = false;

    @Schema(description = "ID fiscal year")
    Long fiscalYearId;

    @Schema(description = "Kỳ kế toán loại")
    Integer periodType;

    @Schema(description = "Kỳ kế toán number")
    Integer periodNumber;

}
