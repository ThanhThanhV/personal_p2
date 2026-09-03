package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Tổng hợp tồn nguồn và danh sách lô phục vụ màn hình TRANSFER")
public class TransferSourceAvailabilityResponse {

    @Schema(description = "Khóa tạm của dòng giao dịch do UI truyền vào")
    Long checkId;

    @Schema(description = "ID hàng hóa")
    Long itemId;

    @Schema(description = "Mã hàng hóa")
    String itemCode;

    @Schema(description = "Tên hàng hóa")
    String itemName;

    @Schema(description = "Hàng hóa có quản lý lô hay không")
    Boolean lotManaged;

    @Schema(description = "UI có bắt buộc chọn một lô đích danh hay không")
    Boolean lotSelectionRequired;

    @Schema(description = "Phương pháp tính giá dùng để sắp xếp/phân bổ lô")
    String pricingMethod;

    @Schema(description = "ID nhà máy được suy ra từ kho")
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

    @Schema(description = "ID vị trí nguồn; null khi quản lý tồn theo kho")
    Long locationId;

    @Schema(description = "Mã vị trí nguồn; null khi quản lý tồn theo kho")
    String locationCode;

    @Schema(description = "Tên vị trí nguồn; null khi quản lý tồn theo kho")
    String locationName;

    @Schema(description = "Đơn vị gốc của hàng hóa")
    String baseUnit;

    @Schema(description = "Đơn vị UI đang chọn")
    String selectedUnit;

    @Schema(description = "Danh sách đơn vị có thể sử dụng")
    List<String> units;

    @Schema(description = "Số lô đang còn tồn tại đúng kho/vị trí nguồn")
    Integer lotCount;

    @Schema(description = "Tổng tồn các lô theo đơn vị gốc")
    BigDecimal lotAvailableBase;

    @Schema(description = "Tổng tồn vật lý các lô trước khi trừ các phiếu TRANSFER đang chờ xử lý")
    BigDecimal lotAvailableBeforePendingBase;

    @Schema(description = "Tổng số lượng đơn vị gốc đang được các phiếu TRANSFER khác chờ xử lý sử dụng")
    BigDecimal pendingTransferBase;

    @Schema(description = "Tồn item_warehouse theo đơn vị gốc")
    BigDecimal warehouseAvailableBase;

    @Schema(description = "Tồn vật lý on_hand của item_warehouse theo đơn vị gốc")
    BigDecimal warehouseOnHandBase;

    @Schema(description = "Tổng lượng giữ allocated của item_warehouse theo đơn vị gốc")
    BigDecimal warehouseAllocatedBase;

    @Schema(description = "Lượng giữ cho đơn bán hàng theo đơn vị gốc")
    BigDecimal warehouseAllocatedSoBase;

    @Schema(description = "Lượng giữ cho phiếu xuất kho theo đơn vị gốc")
    BigDecimal warehouseAllocatedGiBase;

    @Schema(description = "Phần giữ thực tế suy ra từ max(onHand - available, 0) theo đơn vị gốc")
    BigDecimal warehouseHeldBase;

    @Schema(description = "Tồn kho sau khi trừ thêm lượng TRANSFER đang chờ xử lý theo đơn vị gốc")
    BigDecimal warehouseAvailableAfterPendingBase;

    @Schema(description = "Số lượng thực tế có thể điều chuyển theo đơn vị gốc; bằng min(tồn lô, tồn kho)")
    BigDecimal transferableAvailableBase;

    @Schema(description = "Tổng tồn lô sau giữ chỗ theo đơn vị UI đang chọn")
    BigDecimal lotAvailable;

    @Schema(description = "Tồn item_warehouse theo đơn vị UI đang chọn")
    BigDecimal warehouseAvailable;

    @Schema(description = "Tồn vật lý on_hand theo đơn vị UI đang chọn")
    BigDecimal warehouseOnHand;

    @Schema(description = "Tổng lượng giữ allocated theo đơn vị UI đang chọn")
    BigDecimal warehouseAllocated;

    @Schema(description = "Lượng giữ cho đơn bán hàng theo đơn vị UI đang chọn")
    BigDecimal warehouseAllocatedSo;

    @Schema(description = "Lượng giữ cho phiếu xuất kho theo đơn vị UI đang chọn")
    BigDecimal warehouseAllocatedGi;

    @Schema(description = "Phần giữ thực tế suy ra từ onHand - available theo đơn vị UI đang chọn")
    BigDecimal warehouseHeld;

    @Schema(description = "Tồn kho sau khi trừ thêm lượng TRANSFER đang chờ xử lý theo đơn vị UI đang chọn")
    BigDecimal warehouseAvailableAfterPending;

    @Schema(description = "Số lượng thực tế có thể điều chuyển theo đơn vị UI đang chọn")
    BigDecimal transferableAvailable;

    @Schema(description = "Tổng tồn các lô theo từng đơn vị quy đổi")
    Map<String, BigDecimal> lotAvailableByUnit;

    @Schema(description = "Tồn item_warehouse theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseAvailableByUnit;

    @Schema(description = "Tồn vật lý on_hand theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseOnHandByUnit;

    @Schema(description = "Tổng lượng giữ allocated theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseAllocatedByUnit;

    @Schema(description = "Lượng giữ cho đơn bán hàng theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseAllocatedSoByUnit;

    @Schema(description = "Lượng giữ cho phiếu xuất kho theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseAllocatedGiByUnit;

    @Schema(description = "Phần giữ thực tế onHand - available theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseHeldByUnit;

    @Schema(description = "Tồn kho sau khi trừ pending TRANSFER theo từng đơn vị quy đổi")
    Map<String, BigDecimal> warehouseAvailableAfterPendingByUnit;

    @Schema(description = "Số lượng thực tế có thể điều chuyển theo từng đơn vị quy đổi")
    Map<String, BigDecimal> transferableAvailableByUnit;

    @Schema(description = "Danh sách lô khả dụng theo thứ tự phân bổ của TRANSFER")
    List<TransferLotAvailabilityResponse> lots;
}
