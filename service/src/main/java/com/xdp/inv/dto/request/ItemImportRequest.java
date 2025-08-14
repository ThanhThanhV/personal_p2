package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.multipart.MultipartFile;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ItemImportRequest {
    private MultipartFile file;
    @Builder.Default
    private Boolean skipHeader = true;
    @Builder.Default
    private Boolean updateExisting = false;
}
