package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Yêu cầu tra summary tồn nguồn TRANSFER theo lô lớn")
public class TransferSourceBulkAvailabilityRequest {

    @Schema(description = "ID phiếu đang sửa; dùng để không trừ pending của chính phiếu")
    Long invHeaderId;

    @NotEmpty
    @Size(max = 10_000)
    @Schema(description = "Danh sách dòng nguồn chính xác; tối đa 10.000 dòng")
    List<@Valid TransferSourceAvailabilityRequest> rows;
}
