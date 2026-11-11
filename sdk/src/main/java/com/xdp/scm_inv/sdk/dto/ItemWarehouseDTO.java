package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho
@Schema(description = "Tồn hàng hóa theo nhà máy, kho và vị trí")
public class ItemWarehouseDTO extends XDPBaseDTO {

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Kho mã")
    String warehouseCode;

    @Schema(description = "Kho tên")
    String warehouseName;

    @Schema(description = "ID vị trí kho; null khi tồn được quản lý trực tiếp tại kho")
    Long locationId;

    @Schema(description = "Location mã")
    String locationCode;

    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Location tên")
    String locationName;

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Nhà máy mã")
    String siteCode;

    @Schema(description = "Nhà máy tên")
    String siteName;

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
    BigDecimal available;

    // So luong hang thuc te
    @Schema(description = "Số lượng tồn kho thực tế (OnHand)")
    BigDecimal onHand;

    // Ton kho nho nhat
    @Schema(description = "Min on hand")
    Integer minOnHand;

    // Ton kho lon nhat
    @Schema(description = "Max on hand")
    Integer maxOnHand;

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

    @Builder.Default
    @Schema(description = "Số lượng giữ riêng cho yêu cầu/chứng từ điều chuyển kho")
    BigDecimal allocatedTransfer = BigDecimal.ZERO;

    // So luong PO con lai
    @Builder.Default
    @Schema(description = "Số lượng Đơn mua hàng (PO)")
    BigDecimal quantityPo = BigDecimal.ZERO;

    // So luong PP con lai
    @Builder.Default
    @Schema(description = "Số lượng pp")
    BigDecimal quantityPp = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Danh sách đơn vị tồn kho")
    List<Map<String, Object>> stockUnits = new ArrayList<>();

    @Schema(description = "Tên hàng hóa trong kết quả tra tồn")
    String name;

    @Schema(description = "Phương pháp tính giá lấy từ MD")
    String pricingMethod;

    @Schema(description = "Giá nhập gần nhất theo cấp giá")
    BigDecimal lastCost;

    @Schema(description = "Đơn giá vốn tại cấp giá của tồn kho")
    BigDecimal unitCost;

    @Schema(description = "Giá vốn bình quân tại cấp giá của tồn kho")
    BigDecimal averageCost;

    @Schema(description = "Giá trị tồn khả dụng theo giá bình quân tại cấp giá")
    BigDecimal totalAmount;

    @Schema(description = "ID nhóm hàng trong MD dùng để lọc nội bộ", hidden = true)
    @JsonIgnore
    Long goodsGroupId;

    @Schema(description = "ID loại hàng trong MD dùng để lọc nội bộ", hidden = true)
    @JsonIgnore
    Long goodsTypeId;

    public static ItemWarehouseDTO toDTO(ItemWarehouseResponse response) {
        List<Map<String, Object>> stockUnits = StringUtils.parseToList(response.getStockUnits());

        return ItemWarehouseDTO.builder()
                .id(response.getId())
                .code(response.getCode())
                .name(response.getName())
                .pricingMethod(response.getPricingMethod())
                .lastCost(response.getLastCost())
                .unitCost(response.getUnitCost())
                .averageCost(response.getAverageCost())
                .totalAmount(response.getTotalAmount())
                .itemId(response.getItemId())
                .siteId(response.getSiteId())
                .warehouseId(response.getWarehouseId())
                .locationId(response.getLocationId())
                .itemCode(response.getItemCode())
                .itemName(response.getItemName())
                .unit(response.getUnit())
                .siteCode(response.getSiteCode())
                .siteName(response.getSiteName())
                .warehouseCode(response.getWarehouseCode())
                .warehouseName(response.getWarehouseName())
                .locationCode(response.getLocationCode())
                .locationName(response.getLocationName())
                .available(response.getAvailable())
                .onHand(response.getOnHand())
                .allocated(response.getAllocated())
                .allocatedGi(response.getAllocatedGi())
                .allocatedTransfer(response.getAllocatedTransfer())
                .allocatedSo(response.getAllocatedSo())
                .quantityPo(response.getQuantityPo())
                .quantityPp(response.getQuantityPp())
                .stockUnits(stockUnits)
                .build();
    }

    public ItemWarehouseDTO(Long id, Long warehouseId, Long locationId, Long siteId, Long itemId,
                            String warehouseCode, String locationCode, String locationType,
                            String siteCode, String itemCode, String unit, BigDecimal available, BigDecimal onHand,
                            BigDecimal allocated, BigDecimal allocatedSo, BigDecimal allocatedGi,
                            BigDecimal allocatedTransfer,
                            BigDecimal quantityPo, BigDecimal quantityPp,
                            Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.siteCode = siteCode;
        this.itemCode = itemCode;
        this.unit = unit;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        this.allocatedSo = allocatedSo;
        this.allocatedGi = allocatedGi;
        this.allocatedTransfer = allocatedTransfer;
        this.quantityPo = quantityPo;
        this.quantityPp = quantityPp;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemWarehouseDTO(Long id, Long warehouseId, Long locationId, Long siteId, Long itemId,
                            String warehouseCode, String warehouseName,
                            String locationCode, String locationType, String locationName,
                            String siteCode, String siteName,
                            String itemCode, String itemName,
                            String unit, BigDecimal available, BigDecimal onHand, Integer minOnHand, Integer maxOnHand,
                            BigDecimal allocated, BigDecimal allocatedSo, BigDecimal allocatedGi,
                            BigDecimal allocatedTransfer,
                            BigDecimal quantityPo, BigDecimal quantityPp,
                            Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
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
        this.siteName = siteName;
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
        this.allocatedTransfer = allocatedTransfer;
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
        BigDecimal currentAvailable = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(BigDecimal.ZERO);

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi ItemWarehouse
                ItemWarehouseDTO itemWarehouseDTO = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                itemWarehouseDTO.setId(SnowflakeId.getInstance().nextId());
                itemWarehouseDTO.setVersion(0L);
                itemWarehouseDTO.setAllocated(BigDecimal.ZERO);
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
                oldData.put("allocatedTransfer", existing.getAllocatedTransfer());
                oldData.put("quantityPo", existing.getQuantityPo());
                oldData.put("quantityPp", existing.getQuantityPp());

                // So ton kho thuc te
                BigDecimal oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(BigDecimal.ZERO);
                // So hang dat truoc do
                BigDecimal oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(BigDecimal.ZERO);
                // So ton kho hien tai
                BigDecimal updatedOnHand = isDiff ? oldOnHand.subtract(currentAvailable) : oldOnHand.add(currentAvailable);
                BigDecimal updatedAvailable = updatedOnHand.subtract(oldAllocated);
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
            BigDecimal quantity, // null = thi dung lotMasterDTO.getAvailable()
            Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistoryDTOs,
            boolean increase // Tang
    ) {
        BigDecimal qty = Optional.ofNullable(quantity)
                .orElse(Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(BigDecimal.ZERO));

        BigDecimal operand = qty.multiply(increase ? BigDecimal.ONE : BigDecimal.ONE.negate());

        return itemWareHouseDTOByMap.compute(key, (k, existing) -> {
            if (ObjectUtils.isEmpty(existing)) {
                // Tao moi
                ItemWarehouseDTO dto = MapperUtils.copy(lotMasterDTO, new ItemWarehouseDTO());
                dto.setId(SnowflakeId.getInstance().nextId());
                dto.setVersion(0L);
                dto.setAllocated(BigDecimal.ZERO);
                dto.setStatus(ApplicationConstants.STATE_ACTIVE);

                dto.setAvailable(operand);
                dto.setOnHand(operand);

                itemWarehouseHistoryDTOs.add(ItemWarehouseHistoryDTO.buildHistoryChange(dto, invHeaderDTO, lotTransactionDTO));
                return dto;
            } else {
                // History truoc update
                ItemWarehouseDTO oldHistory = MapperUtils.copy(existing, new ItemWarehouseDTO());

                // Update
                BigDecimal oldOnHand = Optional.ofNullable(existing.getOnHand()).orElse(BigDecimal.ZERO);
                BigDecimal oldAllocated = Optional.ofNullable(existing.getAllocated()).orElse(BigDecimal.ZERO);

                BigDecimal newOnHand = oldOnHand.add(operand);
                BigDecimal newAvailable = newOnHand.subtract(oldAllocated);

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
                && Objects.equals(warehouseId, that.warehouseId)
                && Objects.equals(locationId, that.locationId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(unit, itemId, siteId, warehouseId, locationId);
    }

}
