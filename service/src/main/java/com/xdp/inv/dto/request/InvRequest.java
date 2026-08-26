package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvRequest extends BaseRequest<InvHeaderDTO, InvTransactionDTO> {

    /**
     * Chi tiết giao dịch lô dùng riêng cho nghiệp vụ điều chuyển (TRN).
     *
     * @deprecated Transfer V2 dùng {@link #item} với type {@code TRANSFER}.
     */
    @Deprecated(since = "Transfer V2", forRemoval = true)
    @Schema(
            description = "Payload cặp lô của điều chuyển TRN V1; Transfer V2 dùng trường item",
            deprecated = true
    )
    TransactionRequest<LotTransactionDTO> lotItem;

}
