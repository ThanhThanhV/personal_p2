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
public class ItemImportResponse {
    private int totalRows;
    private int successCount;
    private int errorCount;
    private List<String> errors;
    private List<String> warnings;
    
    @Builder.Default
    private String message = "Import completed successfully";
}
