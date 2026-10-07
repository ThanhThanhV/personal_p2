package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Kết quả tra summary tồn nguồn TRANSFER tối đa 10.000 dòng")
public class TransferSourceBulkAvailabilityResponse {

    Integer totalRows;
    Integer uniqueSourceCount;
    Integer validRows;
    Integer invalidRows;

    @Builder.Default
    List<TransferSourceBulkRowResponse> rows = List.of();
}
