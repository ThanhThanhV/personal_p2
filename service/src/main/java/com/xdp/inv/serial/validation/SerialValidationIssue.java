package com.xdp.inv.serial.validation;

import io.swagger.v3.oas.annotations.media.Schema;

/** Mot sai lech phat hien khi doi soat vong doi serial. */
@Schema(name = "SerialValidationIssue", description = "Một sai lệch phát hiện khi đối soát serial")
public record SerialValidationIssue(
        @Schema(description = "Mã message đa ngôn ngữ mô tả sai lệch", example = "serial.validate.snapshot.draft_history.mismatch") String messageKey,
        @Schema(description = "Số lượng mong đợi", example = "2") long expected,
        @Schema(description = "Số lượng thực tế", example = "1") long actual
) {
}
