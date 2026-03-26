package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATE_ACTIVE;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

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

    Long siteId;

    Long warehouseId;
    String warehouseCode;
    String warehouseName;

    Long locationId;
    String locationType;

    // Ngay giao dich
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )
    Date transDate;

    String transCode;

    String transType;

    String action;

    String command;

    String type;

    String description;

    @Builder.Default
    Double quantity = 0D;

    @Builder.Default
    Double available = 0D;

    String transactionRef;

    String unit;

    @Builder.Default
    Double unitCost = 0D;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    // Quan ly lo Goc
    String parentType;

    Long parentId;

    String week;

    Map<String, Object> oldData;

    List<Long> sourceLotIds;

    private static LotHistoryDTO initHistory(
            LotMasterDTO lotMasterDTO,
            InvHeaderDTO invHeaderDTO,
            Long invTransactionId,
            String command
    ) {
        LotHistoryDTO historyDTO = MapperUtils.copy(lotMasterDTO, new LotHistoryDTO());

        historyDTO.setId(SnowflakeId.getInstance().nextId());
        historyDTO.setLotMasterId(lotMasterDTO.getId());
        historyDTO.setItemId(lotMasterDTO.getItemId());
        historyDTO.setSiteId(lotMasterDTO.getSiteId());
        historyDTO.setWarehouseId(lotMasterDTO.getWarehouseId());
        historyDTO.setLocationId(lotMasterDTO.getLocationId());
        historyDTO.setLocationType(lotMasterDTO.getLocationType());
        historyDTO.setParentId(lotMasterDTO.getId());
        historyDTO.setParentType(LotMasterDTO.class.getSimpleName());

        historyDTO.setInvHeaderId(invHeaderDTO.getId());
        historyDTO.setTransCode(invHeaderDTO.getTransCode());
        historyDTO.setTransType(invHeaderDTO.getTransType());
        historyDTO.setTransDate(invHeaderDTO.getTransDate());
        historyDTO.setInvTransactionId(invTransactionId);

        historyDTO.setVersion(0L);
        historyDTO.setNew(true);

        boolean ignoreUnitCost =
                TransactionType.GI.name()
                        .equalsIgnoreCase(invHeaderDTO.getTransaction());

        double unitCost = resolveUnitCost(lotMasterDTO, ignoreUnitCost).doubleValue();
        historyDTO.setUnitCost(unitCost);

        historyDTO.setStatus(STATE_ACTIVE);
        historyDTO.setType(invHeaderDTO.getTransType());
        historyDTO.setAction(invHeaderDTO.getTransaction());
        historyDTO.setCommand(command);
        historyDTO.setWeek(DateUtils.getWeekCurrent());

        return historyDTO;
    }

    private static LotHistoryDTO build(
            LotMasterDTO lotMasterDTO,
            InvHeaderDTO invHeaderDTO,
            Long invTransactionId,
            Double quantity,
            String command
    ) {
        LotHistoryDTO historyDTO = initHistory(
                lotMasterDTO, invHeaderDTO, invTransactionId, command
        );

        double unitCost = historyDTO.getUnitCost();

        historyDTO.setQuantity(quantity);
        historyDTO.setAvailable(lotMasterDTO.getAvailable());
        historyDTO.setTotalAmount(BigDecimal.valueOf(quantity * unitCost));

        return historyDTO;
    }

    private static LotHistoryDTO buildCancel(
            LotMasterDTO lotMasterDTO,
            InvHeaderDTO invHeaderDTO,
            Long invTransactionId,
            Double quantity,
            String command
    ) {
        LotHistoryDTO historyDTO = initHistory(
                lotMasterDTO, invHeaderDTO, invTransactionId, command
        );

        double unitCost = historyDTO.getUnitCost();
        double available = lotMasterDTO.getAvailable();

        historyDTO.setQuantity(quantity);
        historyDTO.setAvailable(available);
        historyDTO.setTotalAmount(BigDecimal.valueOf(quantity * unitCost));

        return historyDTO;
    }

    private static BigDecimal resolveUnitCost(
            LotMasterDTO lotMasterDTO,
            boolean ignoreUnitCost
    ) {
        if (ObjectUtils.isNotEmpty(lotMasterDTO.getUnitCost())) {
            return BigDecimal.valueOf(lotMasterDTO.getUnitCost());
        }

        BigDecimal totalAmount =
                Optional.ofNullable(lotMasterDTO.getTotalAmount())
                        .orElse(BigDecimal.ZERO);

        BigDecimal available =
                BigDecimal.valueOf(
                        Math.max(Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D), 1D)
                );

        BigDecimal unitCost = totalAmount.divide(
                available,
                MathContext.DECIMAL128
        );

        if (!ignoreUnitCost) {
            lotMasterDTO.setUnitCost(unitCost.doubleValue());
        }

        return unitCost;
    }

    public static LotHistoryDTO buildHistory(
            LotMasterDTO lotMasterDTO,
            InvHeaderDTO invHeaderDTO,
            InvTransactionDTO invTransactionDTO,
            String command
    ) {
        return build(lotMasterDTO, invHeaderDTO, invTransactionDTO.getId(), invTransactionDTO.getQuantity(), command);
    }

    public static LotHistoryDTO buildHistory(
            LotMasterDTO newDTO,
            LotMasterDTO oldDTO,
            InvHeaderDTO invHeaderDTO,
            LotTransactionDTO lotTransactionDTO,
            String command
    ) {
        LotHistoryDTO historyDTO = build(newDTO, invHeaderDTO, lotTransactionDTO.getId(), lotTransactionDTO.getQuantity(), command);

        if (ObjectUtils.isNotEmpty(oldDTO)) {
            historyDTO.setOldData(buildOldData(oldDTO));
        }

        return historyDTO;
    }

    public static <T extends BaseTransactionDTO> LotHistoryDTO buildHistory(
            LotMasterDTO newDTO,
            LotMasterDTO oldDTO,
            InvHeaderDTO invHeaderDTO,
            T transaction,
            double quantity,
            String command
    ) {
        LotHistoryDTO historyDTO = buildCancel(newDTO, invHeaderDTO, transaction.getId(), quantity, command);

        if (ObjectUtils.isNotEmpty(oldDTO)) {
            historyDTO.setOldData(buildOldData(oldDTO));
        }

        return historyDTO;
    }

    public static LotHistoryDTO buildHistory(
            LotMasterDTO newDTO,
            LotMasterDTO oldDTO,
            InvHeaderDTO invHeaderDTO,
            LotTransactionDTO lotTransactionDTO,
            Long parentId,
            String command
    ) {
        LotHistoryDTO historyDTO = build(newDTO, invHeaderDTO, lotTransactionDTO.getId(), lotTransactionDTO.getQuantity(), command);

        if (ObjectUtils.isNotEmpty(oldDTO)) {
            historyDTO.setOldData(buildOldData(oldDTO));
        }

        if (ObjectUtils.isNotEmpty(parentId)) {
            historyDTO.setParentId(parentId);
        }

        return historyDTO;
    }

    public static Map<String, Object> buildOldData(LotMasterDTO dto) {
        if (ObjectUtils.isEmpty(dto)) {
            return Map.of();
        }

        Map<String, Object> oldData = new HashMap<>();

        // Them vao History cu
        oldData.put("id", dto.getId());
        oldData.put("available", dto.getAvailable());
        oldData.put("unitCost", dto.getUnitCost());
        oldData.put("totalAmount", dto.getTotalAmount());
        oldData.put("invHeaderId", dto.getInvHeaderId());
        oldData.put("invTransactionId", dto.getInvTransactionId());

        return oldData;
    }

}
