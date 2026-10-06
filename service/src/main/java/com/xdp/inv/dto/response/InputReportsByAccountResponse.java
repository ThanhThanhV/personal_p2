package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputReportsByAccountResponse {
    @Schema(description = "ID tài khoản")
    private String accountId;
    @Schema(description = "Tài khoản tên")
    private String accountName;
    @Schema(description = "Tài khoản mã")
    private String accountCode;
    @Schema(description = "Input warehouses")
    private List<InputWarehouseResponse> inputWarehouses;
}
