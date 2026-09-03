package com.xdp.inv.migrate.dto.gr;

import com.xdp.inv.migrate.dto.common.MigrationDocumentRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request DTO cho nghiệp vụ điều chỉnh phiếu GR")
public class GrAdjustRequest extends MigrationDocumentRequest {

    @Schema(description = "Danh sách dòng cần điều chỉnh hoặc xóa", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<GrAdjustRowRequest> items;
}
