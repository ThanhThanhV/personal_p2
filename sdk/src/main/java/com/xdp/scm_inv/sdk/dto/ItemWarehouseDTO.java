package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.*;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho
public class ItemWarehouseDTO extends XDPBaseDTO {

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
    @Schema(description = "Location mã")
    String locationCode;
    @Schema(description = "Loại vị trí kho")
    String locationType;
    @Schema(description = "Location tên")
    String locationName;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;
    @Schema(description = "Nhà máy mã")
    String siteCode;
    @Schema(description = "Nhà máy tên")
    String siteName;

    @Deprecated
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    // Ton kho thuc te = onHand - allocated
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    Double available;

    // So luong hang thuc te
    @Schema(description = "Số lượng tồn kho thực tế (OnHand)")
    Double onHand;

    // Ton kho nho nhat
    @Schema(description = "Min on hand")
    Integer minOnHand;

    // Ton kho lon nhat
    @Schema(description = "Max on hand")
    Integer maxOnHand;

    // So luong giu
    @Schema(description = "Số lượng tồn kho đã giữ chỗ (Allocated)")
    Double allocated;

    // So luong giu cua Don ban hang
    @Builder.Default
    @Schema(description = "Allocated Đơn bán hàng (SO)")
    Double allocatedSo = 0D;

    // So luong giu cua Xuat kho
    @Builder.Default
    @Schema(description = "Allocated Xuất kho (GI)")
    Double allocatedGi = 0D;

    // So luong PO con lai
    @Builder.Default
    @Schema(description = "Số lượng Đơn mua hàng (PO)")
    Double quantityPo = 0D;

    // So luong PP con lai
    @Builder.Default
    @Schema(description = "Số lượng pp")
    Double quantityPp = 0D;

    @Builder.Default
    List<Map<String, Object>> stockUnits = new ArrayList<>();

    public static ItemWarehouseDTO toDTO(ItemWarehouseResponse response) {
        List<Map<String, Object>> stockUnits = StringUtils.parseToList(response.getStockUnits());

        return ItemWarehouseDTO.builder()
                .itemId(response.getItemId())
                .itemCode(response.getItemCode())
                .itemName(response.getItemName())
                .unit(response.getUnit())
                .siteId(response.getSiteId())
                .siteCode(response.getSiteCode())
                .siteName(response.getSiteName())
                .warehouseId(response.getWarehouseId())
                .warehouseCode(response.getWarehouseCode())
                .warehouseName(response.getWarehouseName())
                .available(response.getAvailable())
                .onHand(response.getOnHand())
                .allocated(response.getAllocated())
                .allocatedGi(response.getAllocatedGi())
                .allocatedSo(response.getAllocatedSo())
                .quantityPo(response.getQuantityPo())
                .quantityPp(response.getQuantityPp())
                .stockUnits(stockUnits)
                .build();
    }

    public ItemWarehouseDTO(Long id, Long warehouseId, Long locationId, String locationType,
                            Long siteId, Long itemId, String unit, Double available, Double onHand,
                            Double allocated, Double allocatedSo, Double allocatedGi,
                            Double quantityPo, Double quantityPp,
                            Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.siteId = siteId;
        this.itemId = itemId;
        this.unit = unit;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        this.allocatedSo = allocatedSo;
        this.allocatedGi = allocatedGi;
        this.quantityPo = quantityPo;
        this.quantityPp = quantityPp;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemWarehouseDTO(Long id, Long warehouseId, String warehouseCode, String warehouseName,
                            Long locationId, String locationCode, String locationType, String locationName,
                            Long siteId, String siteCode, String siteName,
                            Long itemId, String itemCode, String itemName,
                            String unit, Double available, Double onHand, Integer minOnHand, Integer maxOnHand,
                            Double allocated, Double allocatedSo, Double allocatedGi,
                            Double quantityPo, Double quantityPp,
                            Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.locationName = locationName;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.siteName = siteName;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.unit = unit;
        this.available = available;
        this.onHand = onHand;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.allocated = allocated;
        this.allocatedSo = allocatedSo;
        this.allocatedGi = allocatedGi;
        this.quantityPo = quantityPo;
        this.quantityPp = quantityPp;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static ItemWarehouseDTO buildHistory(
            String key,
            InvHeaderDTO headerDTO,
            LotMasterDTO lotMasterDTO,
            Map<Long, Long> lotWithTransactionByMap,
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs,
            boolean isDiff // true = Diff (tru), false = Add (cong)
    ) {
        double currentAvailable = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi ItemWarehouse
                ItemWarehouseDTO itemWarehouseDTO = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                itemWarehouseDTO.setId(SnowflakeId.getInstance().nextId());
                itemWarehouseDTO.setVersion(0L);
                itemWarehouseDTO.setAllocated(0D);
                itemWarehouseDTO.setStatus(ApplicationConstants.STATE_ACTIVE);

                // Set ton kho ban dau
                itemWarehouseDTO.setAvailable(currentAvailable);
                itemWarehouseDTO.setOnHand(itemWarehouseDTO.getAvailable());

                // Sinh history tu ban ghi moi
                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO
                        .buildHistoryGR(headerDTO, itemWarehouseDTO, lotMasterDTO, lotWithTransactionByMap));
                return itemWarehouseDTO;
            } else {
                // Sinh history truoc khi thay doi du lieu cu
                Map<String, Object> oldData = new HashMap<>();
                oldData.put("id", existing.getId());
                oldData.put("available", existing.getAvailable());
                oldData.put("onHand", existing.getOnHand());
                oldData.put("allocated", existing.getAllocated());
                oldData.put("allocatedSo", existing.getAllocatedSo());
                oldData.put("allocatedGi", existing.getAllocatedGi());
                oldData.put("quantityPo", existing.getQuantityPo());
                oldData.put("quantityPp", existing.getQuantityPp());

                // So ton kho thuc te
                double oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(0D);
                // So hang dat truoc do
                double oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(0D);
                // So ton kho hien tai
                double updatedOnHand = isDiff ? oldOnHand - currentAvailable : oldOnHand + currentAvailable;
                double updatedAvailable = updatedOnHand - oldAllocated;
                existing.setAvailable(updatedAvailable);
                existing.setOnHand(updatedOnHand);

                // Sinh history sau khi update
                ItemWarehouseHistoryDTO itemWarehouseHistoryDTO = ItemWarehouseHistoryDTO
                        .buildHistoryGR(headerDTO, existing, lotMasterDTO, lotWithTransactionByMap);
                itemWarehouseHistoryDTO.setOldData(oldData);
                itemWarehouseHistoryDTOs.add(itemWarehouseHistoryDTO);
                return existing;
            }
        });
    }

    public static ItemWarehouseDTO processItemWarehouse(
            String key,
            InvHeaderDTO invHeaderDTO,
            LotMasterDTO lotMasterDTO,
            LotTransactionDTO lotTransactionDTO,
            Double quantity, // null = thi dung lotMasterDTO.getAvailable()
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs,
            boolean increase // Tang
    ) {
        double qty = Optional.ofNullable(quantity)
                .orElse(Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D));

        double operand = qty * (increase ? 1 : -1);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi
                ItemWarehouseDTO dto = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                dto.setId(SnowflakeId.getInstance().nextId());
                dto.setVersion(0L);
                dto.setAllocated(0D);
                dto.setStatus(ApplicationConstants.STATE_ACTIVE);

                dto.setAvailable(operand);
                dto.setOnHand(operand);

                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO.buildHistoryChange(dto, invHeaderDTO, lotTransactionDTO));
                return dto;
            } else {
                // History truoc update
                ItemWarehouseDTO oldHistory = MapperUtils.copy(existing, new ItemWarehouseDTO());

                // Update
                double oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(0D);
                double oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(0D);

                double newOnHand = oldOnHand + operand;
                double newAvailable = newOnHand - oldAllocated;

                existing.setOnHand(newOnHand);
                existing.setAvailable(newAvailable);

                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO.buildHistoryChange(oldHistory, existing, invHeaderDTO, lotTransactionDTO, increase));

                return existing;
            }
        });
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemWarehouseDTO that)) return false;
        return Objects.equals(unit, that.unit)
                && Objects.equals(itemId, that.itemId)
                && Objects.equals(siteId, that.siteId)
                && Objects.equals(warehouseId, that.warehouseId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(unit, itemId, siteId, warehouseId);
    }

}
