package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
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
import java.time.Instant;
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

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "ID inv transaction")
    Long invTransactionId;

    @Schema(description = "ID lô hàng master")
    Long lotMasterId;

    @Deprecated
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Kho mã")
    String warehouseCode;

    @Schema(description = "Kho tên")
    String warehouseName;

    @Deprecated
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    @Schema(description = "Loại vị trí kho")
    String locationType;

    // Ngay giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    @Schema(description = "Mã loại giao dịch")
    String transCode;

    @Schema(description = "Loại giao dịch")
    String transType;

    @Schema(description = "Action")
    String action;

    @Schema(description = "Command")
    String command;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Builder.Default
    @Schema(description = "Số lượng giao dịch")
    Double quantity = 0D;

    @Builder.Default
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    Double available = 0D;

    @Schema(description = "Transaction tham chiếu")
    String transactionRef;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Builder.Default
    @Schema(description = "Đơn giá vốn vật tư")
    Double unitCost = 0D;

    // Total amount = unitCost * quantity
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    // Quan ly lo Goc
    @Schema(description = "Parent loại")
    String parentType;

    @Schema(description = "ID cấp cha")
    Long parentId;

    @Schema(description = "Week")
    String week;

    @Schema(description = "Old data")
    Map<String, Object> oldData;

    @Schema(description = "Source lô hàng ids")
    List<Long> sourceLotIds;

    @Schema(description = "Mã lô hàng master")
    String lotCode;

    private static LotHistoryDTO initHistory(
            LotMasterDTO lotMasterDTO,
            InvHeaderDTO invHeaderDTO,
            Long invTransactionId,
            String command
    ) {
        LotHistoryDTO historyDTO = MapperUtils.copy(lotMasterDTO, new LotHistoryDTO());

        historyDTO.setId(SnowflakeId.getInstance().nextId());
        historyDTO.setLotMasterId(lotMasterDTO.getId());
        historyDTO.setLotCode(lotMasterDTO.getCode());
        historyDTO.setItemId(lotMasterDTO.getItemId());
        historyDTO.setItemCode(lotMasterDTO.getItemCode());
        historyDTO.setSiteId(lotMasterDTO.getSiteId());
        historyDTO.setSiteCode(lotMasterDTO.getSiteCode());
        historyDTO.setWarehouseId(lotMasterDTO.getWarehouseId());
        historyDTO.setWarehouseCode(lotMasterDTO.getWarehouseCode());
        historyDTO.setLocationId(lotMasterDTO.getLocationId());
        historyDTO.setLocationCode(lotMasterDTO.getLocationCode());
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
