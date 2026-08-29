package com.xdp.inv.migrate.dto.gi;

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
@Schema(description = "Request điều chỉnh phiếu xuất GI")
public class GiAdjustRequest extends MigrationDocumentRequest {

    @Schema(description = "Danh sách dòng cần điều chỉnh hoặc xóa", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<GiAdjustRowRequest> items;
}
