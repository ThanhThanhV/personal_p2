package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(name = "SerialDTO", description = "Một mã serial cần import cho vật tư")
public class SerialDTO {

    @Schema(description = "ID dòng dữ liệu nếu caller cần đối chiếu; có thể để trống khi tạo mới", example = "1")
    Long id;

    @Schema(description = "Mã vật tư/hàng hóa trên phiếu GR", example = "PHONE-001", requiredMode = Schema.RequiredMode.REQUIRED)
    private String itemCode;

    @Schema(description = "Mã serial nhà cung cấp; chỉ gồm chữ không dấu, số, dấu chấm, gạch dưới hoặc gạch ngang", example = "SUP-IMEI-0001", requiredMode = Schema.RequiredMode.REQUIRED)
    private String serialCode;

    @Schema(description = "ID đối chiếu của dòng giao dịch; dùng khi cùng vật tư xuất hiện trên nhiều dòng", example = "101")
    private Long transactionCheckId;

    @Schema(description = "Mã lô cần gắn serial; dùng khi một vật tư được nhập vào nhiều lô", example = "LOT-2026-001")
    private String lotCode;


}
