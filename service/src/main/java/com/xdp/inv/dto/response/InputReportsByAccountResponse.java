package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputReportsByAccountResponse {
    private String accountId;
    private String accountName;
    private String accountCode;
    private List<InputWarehouseResponse> inputWarehouses;
}
