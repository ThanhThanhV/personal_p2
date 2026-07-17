package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Hang hoa trong kho
public class ItemWarehouseHistoryDTO extends XDPBaseDTO {

    @Schema(description = "ID vật tư/hàng hóa kho")
    Long itemWarehouseId;

    @Schema(description = "Loại số lượng tồn kho", example = "available")
    String type; // Type tu LOT (available, po, so, etc.)

    @Schema(description = "ID kho hàng nhận")
    Long warehouseId;

    @Schema(description = "Kho mã")
    String warehouseCode;

    @Schema(description = "Kho tên")
    String warehouseName;

    @Schema(description = "ID vị trí kho nhận; null khi nhận trực tiếp tại kho")
    Long locationId;

    @Schema(description = "Location mã")
    String locationCode;

    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Location tên")
    String locationName;

    @Schema(description = "ID nhà máy / chi nhánh nhận")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "ID inv transaction")
    Long invTransactionId;

    @Schema(description = "ID lô hàng transaction")
    Long lotTransactionId;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    // Ton kho thuc te = onHand - allocated
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available;

    // So luong hang thuc te
    @Schema(description = "Số lượng tồn kho thực tế (OnHand)")
    BigDecimal onHand;

    // So luong giu
    @Schema(description = "Số lượng tồn kho đã giữ chỗ (Allocated)")
    BigDecimal allocated;

    // So luong giu cua Don ban hang
    @Builder.Default
    @Schema(description = "Allocated Đơn bán hàng (SO)")
    BigDecimal allocatedSo = BigDecimal.ZERO;

    // So luong giu cua Xuat kho
    @Builder.Default
    @Schema(description = "Allocated Xuất kho (GI)")
    BigDecimal allocatedGi = BigDecimal.ZERO;

    // Chung tu huy
    @Schema(description = "Cancelled")
    Boolean cancelled;

    @Schema(description = "Week")
    String week;

    @Schema(description = "Action")
    String action;

    @Schema(description = "Command")
    String command;

    @Schema(description = "Old data")
    Map<String, Object> oldData;

    public ItemWarehouseHistoryDTO(Long id, Long itemWarehouseId,
                                   Long warehouseId, Long locationId, Long siteId, Long itemId,
                                   String warehouseCode, String warehouseName,
                                   String locationCode, String locationType, String locationName,
                                   String siteCode, String itemCode, Long invHeaderId, Long invTransactionId, Long lotTransactionId, String unit,
                                   Instant transDate, BigDecimal quantity, BigDecimal available, BigDecimal onHand,
                                   BigDecimal allocated, BigDecimal allocatedSo, BigDecimal allocatedGi,
                                   Boolean cancelled, String week, String action, String command, Map<String, Object> oldData,
                                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemWarehouseId = itemWarehouseId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.locationName = locationName;
        this.siteCode = siteCode;
        this.itemCode = itemCode;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotTransactionId = lotTransactionId;
        this.unit = unit;
        this.transDate = transDate;
        this.quantity = quantity;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        this.allocatedSo = allocatedSo;
        this.allocatedGi = allocatedGi;
        this.cancelled = cancelled;
        this.week = week;
        this.action = action;
        this.command = command;
        this.oldData = oldData;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    private static ItemWarehouseHistoryDTO initHistory(
            ItemWarehouseDTO source,
            InvHeaderDTO headerDTO
    ) {
        return initHistory(source, headerDTO, getCommand(headerDTO.getTransaction()));
    }

    private static ItemWarehouseHistoryDTO initHistory(
            ItemWarehouseDTO source,
            InvHeaderDTO headerDTO,
            String command
    ) {
        ItemWarehouseHistoryDTO history =
                MapperUtils.copy(source, new ItemWarehouseHistoryDTO());

        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemWarehouseId(source.getId());
        history.setItemId(source.getItemId());
        history.setSiteId(source.getSiteId());
        history.setWarehouseId(source.getWarehouseId());
        history.setLocationId(source.getLocationId());
        history.setVersion(0L);
        history.setNew(true);

        history.setInvHeaderId(headerDTO.getId());
        history.setTransDate(headerDTO.getTransDate());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(command);
        history.setWeek(DateUtils.getWeekCurrent());

        return history;
    }

    private static void fillTransaction(
            ItemWarehouseHistoryDTO history,
            LotTransactionDTO lotTransactionDTO
    ) {
        history.setInvTransactionId(lotTransactionDTO.getInvTransactionId());
        history.setLotTransactionId(lotTransactionDTO.getId());
        history.setQuantity(lotTransactionDTO.getQuantity());
    }

    private static void fillTransaction(
            ItemWarehouseHistoryDTO history,
            InvTransactionDTO invTransactionDTO
    ) {
        history.setInvTransactionId(invTransactionDTO.getId());
        history.setQuantity(invTransactionDTO.getBaseQuantity());
    }

    private static void fillOldData(
            ItemWarehouseHistoryDTO history,
            ItemWarehouseDTO oldDTO
    ) {
        if (ObjectUtils.isNotEmpty(oldDTO)) {
            history.setOldData(buildOldData(oldDTO));
        }
    }

    public static ItemWarehouseHistoryDTO buildHistoryChange(
            ItemWarehouseDTO dto,
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(dto, headerDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryChange(
            ItemWarehouseDTO oldDTO,
            ItemWarehouseDTO newDTO,
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO,
            boolean increase
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO);
        history.setCommand(getCommand(increase));
        fillOldData(history, oldDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryGR(
            InvHeaderDTO headerDTO,
            ItemWarehouseDTO dto,
            LotMasterDTO lotMasterDTO,
            Map<Long, Long> lotWithTransactionByMap
    ) {
        ItemWarehouseHistoryDTO history = initHistory(dto, headerDTO);

        Long transactionId =
                lotWithTransactionByMap.getOrDefault(
                        lotMasterDTO.getId(),
                        lotMasterDTO.getInvTransactionId()
                );

        history.setInvTransactionId(transactionId);
        history.setQuantity(lotMasterDTO.getQuantity());

        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistory(
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO,
            ItemWarehouseDTO newDTO,
            ItemWarehouseDTO oldDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO);
        fillOldData(history, oldDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryCancelGR(
            InvHeaderDTO headerDTO,
            InvTransactionDTO invTransactionDTO,
            ItemWarehouseDTO newDTO,
            ItemWarehouseDTO oldDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO, ApplicationConstants.Command.DECREASE.name());
        history.setCancelled(true);

        fillOldData(history, oldDTO);
        fillTransaction(history, invTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryCancelGI(
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO,
            ItemWarehouseDTO newDTO,
            ItemWarehouseDTO oldDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO, ApplicationConstants.Command.INCREASE.name());
        history.setCancelled(true);

        fillOldData(history, oldDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static Map<String, Object> buildOldData(ItemWarehouseDTO dto) {
        if (ObjectUtils.isEmpty(dto)) {
            return Map.of();
        }

        // Sinh history truoc khi thay doi du lieu cu
        Map<String, Object> oldData = new HashMap<>();
        oldData.put("id", dto.getId());
        oldData.put("available", dto.getAvailable());
        oldData.put("onHand", dto.getOnHand());
        oldData.put("allocated", dto.getAllocated());
        oldData.put("allocatedSo", dto.getAllocatedSo());
        oldData.put("allocatedGi", dto.getAllocatedGi());

        return oldData;
    }

    private static String getCommand(String type) {
        return (Objects.equals(type, ApplicationConstants.TransactionType.GI.getValue())
                || Objects.equals(type, ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                ? ApplicationConstants.Command.DECREASE.name()
                : ApplicationConstants.Command.INCREASE.name();
    }

    private static String getCommand(boolean increase) {
        return (increase) ? ApplicationConstants.Command.INCREASE.name() : ApplicationConstants.Command.DECREASE.name();
    }

}
