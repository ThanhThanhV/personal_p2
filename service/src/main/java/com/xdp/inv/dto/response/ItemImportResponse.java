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
public class ItemImportResponse {
    @Schema(description = "Tổng rows")
    private int totalRows;
    @Schema(description = "Success count")
    private int successCount;
    @Schema(description = "Error count")
    private int errorCount;
    @Schema(description = "Errors")
    private List<String> errors;
    @Schema(description = "Warnings")
    private List<String> warnings;
    
    @Builder.Default
    @Schema(description = "Thông báo")
    private String message = "Import completed successfully";
}
