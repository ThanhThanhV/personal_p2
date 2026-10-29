package com.xdp.inv.migrate.dto.grpo;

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
@Schema(description = "Request kiểm tra và đồng bộ lại GR-PO")
public class GrPoResyncRequest extends MigrationCodesRequest {

    @Builder.Default
    @Schema(description = "Tính thử đủ nguồn/tồn/history/WAC/giá xuất rồi rollback toàn bộ dữ liệu thử", defaultValue = "true")
    private Boolean check = true;
}
