package com.xdp.inv.handler.import_data.dto;

import com.xdp.scm_inv.sdk.dto.SerialDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@Schema(name = "ImportSerials", description = "Payload gán mã serial nhà cung cấp vào phiếu GR hoặc điều chỉnh tăng ADJ-IN")
public class ImportSerials {

    @Schema(description = "ID đầu phiếu GR hoặc ADJ-IN đang ở trạng thái nháp hoặc chờ duyệt", example = "677134909626880", requiredMode = Schema.RequiredMode.REQUIRED)
    Long headerId;

    @Schema(description = "Danh sách mã serial theo vật tư; phải đủ đúng số lượng cần import", requiredMode = Schema.RequiredMode.REQUIRED)
    List<SerialDTO> serials;
}
