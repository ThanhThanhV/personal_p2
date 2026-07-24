package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Detailed WMS planning request payload containing header and lines")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequest {

    /** Tạo payload chi tiết yêu cầu kho từ header và danh sách dòng đã ánh xạ. */
    public static WmsRequest of(WmsRequestHeaderDTO header, List<WmsRequestLineDTO> lines) {
        return WmsRequest.builder()
                .header(header)
                .lines(lines)
                .build();
    }

    @Schema(description = "Planning request header details")
    WmsRequestHeaderDTO header;

    @Schema(description = "List of planning request lines")
    List<WmsRequestLineDTO> lines;

    @Schema(description = "List of line IDs to delete during update")
    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    @Schema(description = "Cờ điều khiển ném lỗi ngay (true) hay gom báo lỗi theo dòng (false)")
    @Builder.Default
    Boolean showError = true;

}
