package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Logs: Dong bo du lieu
public class LogSyncDataDTO extends XDPBaseDTO {

    // Ma phieu header cua cac loai
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    // Loai
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    // Ngay bat dau
    @Schema(description = "Start ngày")
    Instant startDate;

    // Ngay ket thuc
    @Schema(description = "End ngày")
    Instant endDate;

    // Thoi gian dong bo
    @Schema(description = "Time đồng bộ")
    Double timeSync;

    // Ten ham
    @Schema(description = "Phương pháp")
    String method;

    // Thong tin loi
    @Schema(description = "Thông báo error")
    String messageError;

    // Thong tin loi cu the
    @Schema(description = "Stack trace")
    String stackTrace;

    @Schema(description = "Trạng thái xử lý")
    String state;

}
