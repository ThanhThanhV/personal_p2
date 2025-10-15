package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Date;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Lo hang hoa
public class LotHistoryDTO extends XDPBaseDTO {

    Long lotMasterId;

    Long itemId;

    // Ngay giao dich
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date transDate;

    String transCode;

    String action;

    String command;

    String type;

    String description;

    String location;

    @Builder.Default
    Double quantity = 0D;

    String transactionRef;

    String unit;

    @Builder.Default
    Double unitCost = 0D;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    // Quan ly lo Goc
    String parentType;

    Long parentId;

}
