package com.xdp.scm_inv.sdk.dto;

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
    String code;

    // Loai
    String type;

    // Ngay bat dau
    Instant startDate;

    // Ngay ket thuc
    Instant endDate;

    // Thoi gian dong bo
    Double timeSync;

    // Ten ham
    String method;

    // Thong tin loi
    String messageError;

    // Thong tin loi cu the
    String stackTrace;

    String state;

}
