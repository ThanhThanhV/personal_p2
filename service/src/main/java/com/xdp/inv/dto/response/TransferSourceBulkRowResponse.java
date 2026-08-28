package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Summary tồn nguồn của một dòng TRANSFER trong bulk response")
public class TransferSourceBulkRowResponse {

    @Schema(description = "Vị trí dòng trong request, bắt đầu từ 0")
    Integer rowIndex;

    @Schema(description = "Khóa tạm của dòng giao dịch do UI truyền vào")
    Long checkId;

    @Schema(description = "Dòng có tham chiếu và đơn vị hợp lệ")
    Boolean valid;

    @Builder.Default
    @Schema(description = "Danh sách lỗi của riêng dòng; rỗng nghĩa là hợp lệ")
    List<InfoMessageDTO> infoMessages = List.of();

    @Schema(description = "ID hàng hóa")
    Long itemId;
    @Schema(description = "Mã hàng hóa")
    String itemCode;
    @Schema(description = "Tên hàng hóa")
    String itemName;
    Boolean lotManaged;
    Boolean lotSelectionRequired;
    String pricingMethod;

    @Schema(description = "ID nhà máy")
    Long siteId;
    @Schema(description = "Mã nhà máy")
    String siteCode;
    @Schema(description = "Tên nhà máy")
    String siteName;
    @Schema(description = "ID kho nguồn")
    Long warehouseId;
    @Schema(description = "Mã kho nguồn")
    String warehouseCode;
    @Schema(description = "Tên kho nguồn")
    String warehouseName;
    @Schema(description = "ID vị trí nguồn; null khi quản lý theo kho")
    Long locationId;
    @Schema(description = "Mã vị trí nguồn; null khi quản lý theo kho")
    String locationCode;
    @Schema(description = "Tên vị trí nguồn; null khi quản lý theo kho")
    String locationName;

    String baseUnit;
    String selectedUnit;

    Integer lotCount;
    BigDecimal lotAvailableBeforePendingBase;
    BigDecimal pendingTransferBase;
    BigDecimal lotAvailableBase;

    BigDecimal warehouseOnHandBase;
    BigDecimal warehouseAllocatedBase;
    BigDecimal warehouseAllocatedSoBase;
    BigDecimal warehouseAllocatedGiBase;
    BigDecimal warehouseHeldBase;
    BigDecimal warehouseAvailableBase;
    BigDecimal warehouseAvailableAfterPendingBase;
    BigDecimal transferableAvailableBase;

    BigDecimal lotAvailableBeforePending;
    BigDecimal lotAvailable;
    BigDecimal pendingTransfer;
    BigDecimal warehouseOnHand;
    BigDecimal warehouseAllocated;
    BigDecimal warehouseAllocatedSo;
    BigDecimal warehouseAllocatedGi;
    BigDecimal warehouseHeld;
    BigDecimal warehouseAvailable;
    BigDecimal warehouseAvailableAfterPending;
    BigDecimal transferableAvailable;
}
