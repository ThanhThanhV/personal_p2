package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.List;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PROTECTED)
@Schema(description = "Kết quả xử lý chứng từ; kiểm item.error và lỗi theo dòng trước khi coi lần lưu thành công.")
public class BaseResponse<H extends XDPBaseDTO, B extends InfoResponse> {

    @Schema(description = "Đầu phiếu khi thành công; không trả đầu phiếu đã lưu khi item.error=true.", nullable = true)
    H header;

    @Schema(description = "Cờ lỗi và các thông báo theo checkId. Khi có lỗi, toàn bộ transaction bị rollback.")
    B item;

    @SuppressWarnings("unchecked")
    public <R extends BaseResponse<H, B>> R buildInfoResponse(
            H dto,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        InfoResponse infoResponse = InfoResponse.builder()
                .error(ObjectUtils.isNotEmpty(infoMessages))
                .infoMessages(infoMessages)
                .build();

        if (!infoResponse.isError()) {
            this.header = dto;
        }

        this.item = (B) infoResponse;

        return (R) this;
    }
}
