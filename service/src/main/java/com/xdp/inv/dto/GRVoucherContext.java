package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.sql.Connection;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class GRVoucherContext {
    InvHeaderDTO header;
    List<InvTransactionDTO> transactions;
    Connection connection;
}
