package com.xdp.inv.wms.request.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Yêu cầu Nhập/Xuất kho (Planning Request Header)")
public class WmsRequestHeaderDTO extends XDPBaseDTO {

    @Schema(description = "Mã yêu cầu kho")
    String code;

    @Schema(description = "Loại yêu cầu (REQ-GR / REQ-GI / REQ-TRN / REQ-ADJ)")
    String type;

    @Schema(
            description = "Inbound request mode. FE sends 1 for DIRECT or 2 for PO; API stores/returns text.",
            allowableValues = {"1", "2", "DIRECT", "PO"},
            example = "1"
    )
    String mode;

    @Schema(description = "Trạng thái thực hiện nghiệp vụ (NEW / IN_PROGRESS / COMPLETED / CANCELLED)")
    String state;

    @Schema(description = "Tự động đẩy sang Layer 1 khi duyệt (Auto Push)")
    Boolean autoPush;

    @Schema(description = "ID bộ phận yêu cầu")
    Long orgId;

    @Schema(description = "Mã bộ phận yêu cầu")
    String orgCode;

    @Schema(description = "Nhà cung cấp")
    String supplier;

    @Schema(description = "Ngày nhận/giao dự kiến")
    Instant expectedDate;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "ID loại yêu cầu danh mục")
    Long cateRequestId;

    @Schema(description = "Mã loại yêu cầu danh mục")
    String cateRequestCode;

    @Schema(description = "Cờ điều khiển ném lỗi ngay (true) hay gom báo lỗi theo dòng (false)")
    @Builder.Default
    Boolean showError = true;

}
