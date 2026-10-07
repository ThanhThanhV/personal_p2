package com.xdp.inv.migrate.dto.grpo;

import com.xdp.inv.migrate.dto.common.MigrationCodesRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request đồng bộ lại nhiều GR độc lập")
public class GrPoRetryBatchRequest extends MigrationCodesRequest {
}
