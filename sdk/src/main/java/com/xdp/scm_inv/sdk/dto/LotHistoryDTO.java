package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CommonUtils;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Lo hang hoa
public class LotHistoryDTO extends XDPBaseDTO {

    Long invHeaderId;

    Long invTransactionId;

    Long lotMasterId;

    Long itemId;

    // Ngay giao dich
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date transDate;

    String transCode;

    String transType;

    String action;

    String command;

    String type;

    String description;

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

    Map<String, Object> oldData;

    public static LotHistoryDTO buildHistory(
            LotMasterDTO lotMasterDTO,
            InvHeaderDTO invHeaderDTO,
            InvTransactionDTO invTransactionDTO,
            String command
    ) {
        LotHistoryDTO historyDTO = MapperUtils.copy(lotMasterDTO, new LotHistoryDTO());
        historyDTO.setId(SnowflakeId.getInstance().nextId());
        historyDTO.setLotMasterId(lotMasterDTO.getId());
        historyDTO.setParentId(lotMasterDTO.getId());
        historyDTO.setParentType(LotMasterDTO.class.getSimpleName());
        historyDTO.setInvHeaderId(invHeaderDTO.getId());
        historyDTO.setTransCode(invHeaderDTO.getTransCode());
        historyDTO.setTransType(invHeaderDTO.getTransType());
        historyDTO.setTransDate(invHeaderDTO.getTransDate());
        historyDTO.setInvTransactionId(invTransactionDTO.getId());
        historyDTO.setNew(true);

        // Giao dich Xuat thi khong can update don gia
        boolean ignoreUnitCost = invHeaderDTO.getTransaction().equalsIgnoreCase(ApplicationConstants.TransactionType.GI.name());

        if (ObjectUtils.isEmpty(historyDTO.getUnitCost())) {
            double unitCost = CommonUtils.round(
                    Optional.ofNullable(lotMasterDTO.getTotalAmount())
                            .map(BigDecimal::doubleValue)
                            .orElse(0D)
                            / Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(1D)
            );
            lotMasterDTO.setUnitCost(!ignoreUnitCost ? unitCost : lotMasterDTO.getUnitCost());
            historyDTO.setUnitCost(unitCost);
        }

        // Quantity: Neu giam thi doi dau
        double available = lotMasterDTO.getAvailable();
        historyDTO.setQuantity(available);

        // Total amount = available * unitCost
        historyDTO.setTotalAmount(BigDecimal.valueOf(historyDTO.getQuantity() * lotMasterDTO.getUnitCost()));

        historyDTO.setStatus(ApplicationConstants.STATE_ACTIVE);
        historyDTO.setAction(invHeaderDTO.getTransaction());
        historyDTO.setCommand(command);
        return historyDTO;
    }

}
