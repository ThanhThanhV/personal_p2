package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import lombok.*;

import java.util.List;

/** Payload import master data quy cách đã được parse từ Excel/CSV thành JSON. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "ItemPackagingImportRequest", description = "Yêu cầu import nhiều quy cách đóng gói")
@Deprecated(forRemoval = true)
public class ItemPackagingImportRequest {

    @Builder.Default
    @Schema(description = "Chế độ import", example = "CREATE_ONLY",
            allowableValues = {"CREATE_ONLY", "UPDATE_ONLY", "UPSERT"})
    String mode = "CREATE_ONLY";

    @Builder.Default
    @Schema(description = "Chỉ kiểm tra dữ liệu, không ghi database")
    boolean dryRun = false;

    @Builder.Default
    @Schema(description = "True: một dòng lỗi thì không ghi dòng nào; false: vẫn ghi các dòng hợp lệ")
    boolean atomic = true;

    @NotEmpty
    @Schema(description = "Các dòng dữ liệu theo đúng thứ tự trong file")
    List<ItemPackagingRequest> rows;
}
