package com.xdp.inv.migrate.dto.transfer;

import com.xdp.inv.migrate.dto.common.MigrationCodesRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request đồng bộ lại phiếu TRANSFER nháp/chờ duyệt bằng migration độc lập")
public class TransferSyncRequest extends MigrationCodesRequest {

    @Builder.Default
    @Schema(description = "Chỉ kiểm tra và dựng kế hoạch, không thay đổi dữ liệu", defaultValue = "false")
    private Boolean check = false;
}
