package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.List;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Chọn nguồn tham chiếu theo header/dòng; list-by/for-inv loại trùng khi hai selector "
            + "cùng chỉ một dòng")
@Deprecated(forRemoval = true)
public class SiteRequest {

    @Schema(description = "Lọc mã Site nguồn; bỏ trống để lấy các Site được chọn", example = "SITE-A")
    String siteCode;

    @ArraySchema(schema = @Schema(implementation = IDTypeRequest.class),
            arraySchema = @Schema(description = "Danh sách chọn HEADER/TRANSACTION, cho phép trộn hai loại"))
    @Builder.Default
    List<IDTypeRequest> requests = Collections.emptyList();

    @Schema(description = "Vật tư/hàng hóa loại")
    String itemType;

}
