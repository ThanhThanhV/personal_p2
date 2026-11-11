package com.xdp.inv.dto.response;

import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả validation/xử lý của một dòng import.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "ItemPackagingImportRowResult", description = "Kết quả từng dòng import Packaging")
@Deprecated(forRemoval = true)
public class ItemPackagingImportRowResult {

    @Schema(description = "ID correlation do FE truyền vào")
    Long id;

    @Schema(description = "Số dòng dữ liệu, bắt đầu từ 1")
    int rowNumber;

    @Schema(description = "Mã quy cách")
    String code;

    @Schema(description = "Hành động dự kiến/đã làm", allowableValues = {"CREATE", "UPDATE", "SKIP"})
    String action;

    @Builder.Default
    @Schema(description = "Dòng hợp lệ")
    boolean valid = true;

    @Builder.Default
    @Schema(description = "Danh sách lỗi tiếng Việt")
    List<InfoMessageDTO> errors = new ArrayList<>();

    /**
     * Thêm lỗi theo mã validation; nội dung được dịch từ message bundle theo locale hiện tại.
     */
    public void addError(String field, ApplicationConstants.ValidationCode code, Object... args) {
        valid = false;
        action = "SKIP";
        errors.add(InfoMessageDTO.builder()
                .field(field)
                .message(MessageContext.getMessage(code.getMsg(), args))
                .build());
    }
}
