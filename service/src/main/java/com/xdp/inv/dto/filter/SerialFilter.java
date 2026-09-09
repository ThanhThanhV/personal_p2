package com.xdp.inv.dto.filter;

import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "SerialFilter", description = "Bộ lọc tra cứu serial; trường null hoặc rỗng được hiểu là không lọc")
public class SerialFilter {

    @Schema(description = "Từ khóa tìm gần đúng theo mã serial, mã serial nhà cung cấp, vật tư, lô, site hoặc kho", example = "SN-2026-0001")
    private String keyword;

    @Schema(description = "Trạng thái master serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "ACTIVE")
    private String state;

    @Schema(description = "ID đầu phiếu kho; dùng chủ yếu cho API tra cứu theo chứng từ", example = "677134909626880")
    private Long headerId;

    @Schema(description = "Danh sách ID dòng giao dịch kho cần lọc", example = "[677134909626881,677134909626882]")
    private List<Long> transactionIds;

    public String getKeyword() {
        return StringUtils.isNotEmpty(keyword) ? keyword.trim() : "#";
    }

    public Long getHeaderId() {
        return headerId != null ? headerId : -1L;
    }

    public List<Long> getTransactionIds() {
        return transactionIds != null && !transactionIds.isEmpty()
                ? transactionIds
                : List.of(-1L);
    }

    public String getState() {
        return StringUtils.isNotEmpty(state) ? state.trim() : "#";
    }


}
