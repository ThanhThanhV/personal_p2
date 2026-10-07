package com.xdp.inv.handler.import_data.dto;

import com.xdp.scm_inv.sdk.dto.SerialDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(
        name = "ImportSerials",
        description = "Payload import master supplier hoặc gán serial supplier vào phiếu nhập. Khi gắn phiếu, master có sẵn được tái sử dụng và mã mới được tạo ngay trong cùng transaction. Mỗi dòng chỉ nhập itemCode và supplierSerialCode; serialCode nội bộ luôn do hệ thống sinh. UI nên truyền checkId duy nhất cho từng dòng để đối chiếu errors.rows")
public class ImportSerials {

    @Schema(description = "ID đầu phiếu GR/ADJ-IN; để trống khi import danh mục serial nhà cung cấp trước", example = "677134909626880")
    Long headerId;

    @Schema(
            description = "Danh sách itemCode, supplierSerialCode và checkId đối chiếu; khi gán vào phiếu phải đủ đúng số lượng serial supplier cần nhập",
            requiredMode = Schema.RequiredMode.REQUIRED)
    List<SerialDTO> serials;
}
