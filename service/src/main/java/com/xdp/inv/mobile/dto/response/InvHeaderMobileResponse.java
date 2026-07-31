package com.xdp.inv.mobile.dto.response;

import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvHeaderMobileResponse extends XDPBaseDTO {

    @Schema(description = "Mã giao dịch")
    String transactionCode;

    @Schema(description = "Số chứng từ")
    String documentNumber;

    @Schema(description = "Ngày chứng từ")
    Instant documentDate;

    @Schema(description = "Số hóa đơn tham chiếu")
    String referenceInvoiceNumber;

    @Schema(description = "Ngày giao dịch")
    Instant transactionDate;

    @Schema(description = "Kỳ kế toán")
    String accountingPeriod;

    @Schema(description = "Ghi chú")
    String note;

    public static InvHeaderMobileResponse of(InvHeader invHeader) {
        return InvHeaderMobileResponse.builder()
                .id(invHeader.getId())
                .transactionCode(invHeader.getTransCode())
                .documentNumber(invHeader.getDocumentNo())
                .documentDate(invHeader.getDocumentDate())
                .referenceInvoiceNumber(invHeader.getInvoiceNo())
                .transactionDate(invHeader.getTransDate())
                .accountingPeriod(invHeader.getPeriod())
                .note(invHeader.getDescription())

                .status(invHeader.getStatus())
                .createBy(invHeader.getCreateBy())
                .createDate(invHeader.getCreateDate())
                .updateBy(invHeader.getUpdateBy())
                .modifiedDate(invHeader.getModifiedDate())

                .build();
    }
}
