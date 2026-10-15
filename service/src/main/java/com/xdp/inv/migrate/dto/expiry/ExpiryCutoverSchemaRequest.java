package com.xdp.inv.migrate.dto.expiry;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** Schema dùng chung mọi company; chuẩn bị riêng để không giữ khóa DDL khi backfill. */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Kiểm tra hoặc bổ sung schema HSD theo danh sách cố định, không sửa dữ liệu nghiệp vụ")
public class ExpiryCutoverSchemaRequest extends MigrationKeyRequest {

    @Schema(description = "Mặc định chỉ kiểm tra metadata, không DDL/DML", defaultValue = "true")
    private Boolean check = true;

    @Schema(description = "Bắt buộc true khi bổ sung schema: đã backup và dừng writer của TẤT CẢ company")
    private Boolean writesPausedConfirmed = false;
}
