package com.xdp.inv.migrate.dto.expiry;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;

import java.util.List;

@Value
@Builder
@Schema(description = "Kết quả schema HSD dùng chung; ready chỉ xác nhận schema trong phạm vi HSD, không xác nhận dữ liệu sạch")
public class ExpiryCutoverSchemaResponse {

    @Schema(description = "True: chỉ kiểm tra metadata")
    boolean check;

    @Schema(description = "Schema sẵn sàng để chạy API sync")
    boolean ready;

    @Schema(description = "Có lỗi schema chưa xử lý; không chạy backfill")
    boolean blocked;

    @Schema(description = "Có thực thi DDL và commit thành công trong request này")
    boolean changed;

    @Schema(description = "Các thành phần đã bổ sung/chuẩn hóa; rỗng khi chỉ kiểm tra hoặc schema đã đủ")
    List<String> actions;

    @Schema(description = "Các lỗi schema còn lại, không chứa dữ liệu nghiệp vụ")
    List<ExpiryCutoverSchemaIssue> issues;
}
