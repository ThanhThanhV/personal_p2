package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/**
 * Contract dòng giao dịch kho dùng chung cho API và đồng bộ liên service.
 *
 * <p>Trong luồng nhập, manufacturedAt/expiredAt là ngày thực tế; snapshot cấu hình
 * nằm tại data.expiryPolicy kế thừa từ BaseTransactionDTO. Kho chỉ thay khóa HSD,
 * giữ các khóa metadata khác. refreshExpiryPolicy là input xử lý nháp.</p>
 *
 * <p>GR-PO auto phải đủ ngày và kho tự gán catalog khi Item dùng lô thủ công.
 * GR-PO manual được nhận nháp thiếu ngày/catalog; lưu lại và gửi duyệt tại kho
 * phải kiểm tra đầy đủ. Các giao dịch dùng lô giữ ngày lô đã có, không tính lại HSD.</p>
 */
@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Dòng giao dịch kho, gồm ngày thực tế và snapshot HSD trong data.expiryPolicy. "
        + "Trong một phiếu chỉ một dòng cho cùng hàng/nhà máy/kho/vị trí; nhiều phân bổ lô của một dòng vẫn hợp lệ.")
public class InvTransactionDTO extends BaseTransactionDTO {

    @Schema(description = "Ngày sản xuất thực tế của dòng nhập; bắt buộc với MANUFACTURE_DATE khi lưu/gửi duyệt "
            + "tại kho. GR-PO syncAuto=false được nhận nháp thiếu ngày để bổ sung sau.",
            type = "string", format = "date-time", example = "2026-09-30T17:00:00Z", nullable = true)
    Instant manufacturedAt;

    @Schema(description = "Mốc hết hạn loại trừ: 00:00 ngày kế tiếp sau HSD theo Asia/Ho_Chi_Minh. "
            + "Công thức do server tính, không sửa tay; MANUAL truyền trực tiếp mốc này, server giữ nguyên. "
            + "Có thể trống với hàng không quản lý HSD hoặc GR-PO thủ công vừa nhận nháp.",
            type = "string", format = "date-time", example = "2026-10-31T17:00:00Z", nullable = true)
    Instant expiredAt;

    @Schema(description = "Bật khi người dùng chủ động cập nhật cấu hình HSD của nháp. Thiếu cờ này, snapshot lệch "
            + "phiên bản bị chặn (7601).", defaultValue = "false", example = "false")
    Boolean refreshExpiryPolicy;

    @Schema(description = "ID dòng kiểm kê (alias của refId). AUDIT tham chiếu theo từng dòng: refType=AUDIT, refHeaderCode=mã kiểm kê, refId=ID dòng kiểm kê. Nếu gửi auditDetailId thì phải khớp refId.",
            example = "689451593111808")
    Long auditDetailId;

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Khóa tương quan của dòng payload/import để nhận lỗi trong infoMessages; "
            + "giữ ổn định cả khi ID DB được sinh lại.", example = "-1")
    Long checkId;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "ID lệnh sản xuất MRP gắn với dòng giao dịch kho", example = "677118891727616")
    Long prdOrdId;

    @Schema(description = "Mã lệnh sản xuất snapshot để hiển thị và tra cứu tại Kho", example = "PRO-2026-08-000060")
    String prdOrdCode;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "Mã lô hàng")
    String lotCode;

    @Builder.Default
    @Schema(description = "Snapshot cấu hình dùng lô thủ công tại thời điểm lưu dòng; "
            + "backend lấy từ Item, không nhận quyết định của client", defaultValue = "false")
    Boolean useManualLot = false;

    @Schema(description = "ID danh mục lô thủ công; bắt buộc khi lưu/gửi duyệt GR tại kho với useManualLot=true. "
            + "GR-PO auto do kho tự tìm/tạo và gán; GR-PO manual vừa nhận nháp được thiếu để bổ sung. "
            + "Item không dùng lô thủ công phải để null.", nullable = true)
    Long selectedLotCatalogId;

    @Schema(description = "Mã Lot Catalog nhập từ file GR. Backend tra mã trong company và chuyển thành selectedLotCatalogId; Item AUTO bỏ qua giá trị này",
            example = "LOT-2026-09")
    String selectedLotCatalogCode;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Đơn vị tính cơ sở")
    String unitBase;

    @Schema(description = "Số ngày tồn kho theo cấu hình hiện hữu; số ngày tính HSD nằm trong "
            + "cấu hình Item và snapshot data.expiryPolicy.expiryDays.")
    Integer shelfLife;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    // Loai giao dich lay tu MD transactionType lay truong Code
    @Schema(description = "Mã loại giao dịch")
    String transCode;

    // Loai giao dich lay tu MD transactionType lay truong Type
    @Schema(description = "Loại giao dịch")
    String transType;

    @Schema(description = "Mã nghiệp vụ giao dịch")
    String transaction;

    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    // Tai khoan ghi co
    @Schema(description = "Tài khoản kế toán ghi Có")
    String credit;

    // Tai khoan ghi no
    @Schema(description = "Tài khoản kế toán ghi Nợ")
    String debit;

    // He thong tai khoan
    @Schema(description = "ID hệ thống tài khoản (COA)")
    Long coaId;

    // So ke toan
    @Schema(description = "ID sổ cái kế toán (SOB)")
    Long sobId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    @Schema(description = "Tên vị trí kho")
    String locationName;

    @Schema(description = "Tên kho hàng")
    String warehouseName;

    @Schema(description = "Mã nhà máy / chi nhánh đích của điều chuyển")
    String toSiteCode;

    @Schema(description = "Tên nhà máy / chi nhánh đích của điều chuyển")
    String toSiteName;

    @Schema(description = "Mã kho đích của điều chuyển")
    String toWarehouseCode;

    @Schema(description = "Tên kho đích của điều chuyển")
    String toWarehouseName;

    @Schema(description = "Mã vị trí kho đích của điều chuyển")
    String toLocationCode;

    @Schema(description = "Tên vị trí kho đích của điều chuyển")
    String toLocationName;

    @Schema(description = "ID nhà máy / chi nhánh đích của điều chuyển")
    Long toSiteId;

    @Schema(description = "ID kho đích của điều chuyển")
    Long toWarehouseId;

    @Schema(description = "ID vị trí kho đích của điều chuyển")
    Long toLocationId;

    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    // Duong dan Vi tri trong kho
    @Schema(description = "Đường dẫn vị trí kho")
    String locationPath;

    // Loai Vi tri trong kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Số lượng nhập hàng từ GR tại lần nhận này, theo đơn vị dòng Kho; backend tính")
    BigDecimal receiptOrderQuantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "ID quy cách đóng gói được chọn hoặc hệ thống tự xác định")
    Long itemPackagingId;

    @Schema(description = "Mã quy cách đóng gói snapshot tại thời điểm ghi nhận")
    String packagingCode;

    @Schema(description = "Barcode quy cách đóng gói snapshot tại thời điểm ghi nhận")
    String packagingBarcode;

    @Schema(description = "Nguồn chọn quy cách",
            allowableValues = {"MANUAL", "BARCODE", "DEFAULT", "AUTO_UNIQUE", "NONE"})
    String packagingSelectionSource;

    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    // Total Amount = unitCost * quantity
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    /**
     * MANUAL_SPECIFIC_COST:
     * SUM(lot.quantity * lot.unitCost) - SUM(lot.quantity * lot.unitCostAtTime).
     * Chi tiết chênh lệch từng lô được tính trực tiếp từ hai giá trên lot_transaction,
     * không lưu thêm một cột chênh lệch tại cấp lô.
     */
    @Schema(description = "Chênh lệch giá vốn thủ công so với giá trị xuất kho theo giá gốc của lô")
    BigDecimal costVarianceAmount;

    // Gia tri chenh lech dung cho Dieu chinh
    @Schema(description = "Giá trị chênh lệch điều chỉnh")
    BigDecimal adjustDiffAmount;

    // Dieu chinh Hang hoa Hoa don day sang (TK: 156)
    @Schema(description = "Chênh lệch giá trị hàng hóa điều chỉnh")
    BigDecimal adjustInvDiffAmount;

    // Dieu chinh Gia von Hoa don day sang (TK: 632)
    @Schema(description = "Chênh lệch giá vốn hàng bán điều chỉnh")
    BigDecimal adjustCogsDiffAmount;

    @Schema(description = "Trạng thái xử lý")
    String state;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Trạng thái của phiếu kho")
    Integer headerStatus;

    @Schema(description = "Cau hinh check kho")
    String configWarehouse;

    // flag hàng KM
    Boolean isDiscountItem;

    @Schema(description = "Danh sách hạch toán kế toán chi tiết")
    List<InvAccountingDTO> invAccountingDTOs;

    @Builder.Default
    @Schema(description = "Danh sách giao dịch lô")
    List<LotTransactionDTO> lotTransactions = new ArrayList<>();

    @Builder.Default
    @Schema(description = "Danh sách thông tin lô hàng")
    List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();

    /**
     * Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD.
     */
    public InvTransactionDTO(
            Long id, String code, String type, Long refId, String refCode, String refHeaderCode, Long prdOrdId,
            String prdOrdCode, Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
            Long selectedLotCatalogId, Long itemId, String unitBase, String pricingMethod, String transCode,
            String transType, String transaction, Instant transDate, Long siteId, Long warehouseId, String credit,
            String debit, Long coaId, Long sobId, Long locationId, String locationPath, String locationType,
            BigDecimal quantity, String unit, Long itemPackagingId, String packagingCode, String packagingBarcode,
            String packagingSelectionSource, BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount,
            String state, String description, Integer headerStatus, Long companyId, Instant createDate,
            String createBy, Instant modifiedDate, String updateBy, Long version, Integer status,
            Instant manufacturedAt, Instant expiredAt, Map<String, Object> data) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.refHeaderCode = refHeaderCode;
        this.prdOrdId = prdOrdId;
        this.prdOrdCode = prdOrdCode;
        this.invHeaderId = invHeaderId;
        setLotId(lotId);
        this.lotCode = lotCode;
        this.useManualLot = useManualLot;
        this.selectedLotCatalogId = selectedLotCatalogId;
        setItemId(itemId);
        this.unitBase = unitBase;
        this.pricingMethod = pricingMethod;
        this.transCode = transCode;
        this.transType = transType;
        this.transaction = transaction;
        this.transDate = transDate;
        setSiteId(siteId);
        setWarehouseId(warehouseId);
        this.credit = credit;
        this.debit = debit;
        this.coaId = coaId;
        this.sobId = sobId;
        setLocationId(locationId);
        this.locationPath = locationPath;
        this.locationType = locationType;
        this.quantity = quantity;
        this.unit = unit;
        this.itemPackagingId = itemPackagingId;
        this.packagingCode = packagingCode;
        this.packagingBarcode = packagingBarcode;
        this.packagingSelectionSource = packagingSelectionSource;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.state = state;
        this.description = description;
        this.headerStatus = headerStatus;
        this.manufacturedAt = manufacturedAt;
        this.expiredAt = expiredAt;
        setData(data == null ? null : new LinkedHashMap<>(data));
        if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(type)
                && refId != null && refHeaderCode != null && !refHeaderCode.isBlank()) {
            this.refType = "AUDIT";
            this.auditDetailId = refId;
        }
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /**
     * Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD.
     */
    public InvTransactionDTO(
            Long id, String code, String type, Long refId, String refCode, String refHeaderCode, Long invHeaderId,
            Long lotId, String lotCode, Boolean useManualLot, Long selectedLotCatalogId, Long itemId,
            String unitBase, String pricingMethod, String transCode, String transType, String transaction,
            Instant transDate, Long siteId, Long warehouseId, String credit, String debit, Long coaId, Long sobId,
            Long locationId, Long toSiteId, Long toWarehouseId, Long toLocationId, String locationPath,
            String locationType, BigDecimal quantity, String unit, Long itemPackagingId, String packagingCode,
            String packagingBarcode, String packagingSelectionSource, BigDecimal standardCost, BigDecimal unitCost,
            BigDecimal totalAmount, String state, String description, Integer headerStatus, Long companyId,
            Instant createDate, String createBy, Instant modifiedDate, String updateBy, Long version,
            Integer status, Instant manufacturedAt, Instant expiredAt, Map<String, Object> data) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.refHeaderCode = refHeaderCode;
        this.invHeaderId = invHeaderId;
        setLotId(lotId);
        this.lotCode = lotCode;
        this.useManualLot = useManualLot;
        this.selectedLotCatalogId = selectedLotCatalogId;
        setItemId(itemId);
        this.unitBase = unitBase;
        this.pricingMethod = pricingMethod;
        this.transCode = transCode;
        this.transType = transType;
        this.transaction = transaction;
        this.transDate = transDate;
        setSiteId(siteId);
        setWarehouseId(warehouseId);
        this.credit = credit;
        this.debit = debit;
        this.coaId = coaId;
        this.sobId = sobId;
        setLocationId(locationId);
        this.toSiteId = toSiteId;
        this.toWarehouseId = toWarehouseId;
        this.toLocationId = toLocationId;
        this.locationPath = locationPath;
        this.locationType = locationType;
        this.quantity = quantity;
        this.unit = unit;
        this.itemPackagingId = itemPackagingId;
        this.packagingCode = packagingCode;
        this.packagingBarcode = packagingBarcode;
        this.packagingSelectionSource = packagingSelectionSource;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.state = state;
        this.description = description;
        this.headerStatus = headerStatus;
        this.manufacturedAt = manufacturedAt;
        this.expiredAt = expiredAt;
        setData(data == null ? null : new LinkedHashMap<>(data));
        if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(type)
                && refId != null && refHeaderCode != null && !refHeaderCode.isBlank()) {
            this.refType = "AUDIT";
            this.auditDetailId = refId;
        }
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /**
     * Projection nhẹ dùng chung cho GR/GI/ADJ và các luồng legacy không cần
     * storage đích. Không thêm join TRANSFER vào các query dùng chung.
     */
    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
                             Long selectedLotCatalogId,
                             Long itemId, String itemCode, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType,
                             String transaction,
                             Instant transDate, Long siteId, String siteCode, Long warehouseId, String warehouseCode,
                             String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationCode, String locationPath, String locationType,
                             BigDecimal quantity, String unit,
                             Long itemPackagingId, String packagingCode, String packagingBarcode,
                             String packagingSelectionSource,
                             BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount, String state,
                             String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this(
                id, code, type, refId, refCode, refHeaderCode,
                invHeaderId, lotId, lotCode, useManualLot,
                selectedLotCatalogId,
                itemId, itemCode, null, unitBase,
                shelfLife, pricingMethod, transCode, transType, transaction, transDate,
                siteId, siteCode, null,
                warehouseId, warehouseCode, null,
                credit, debit, coaId, sobId,
                locationId, locationCode, null,
                null, null, null,
                null, null, null,
                null, null, null,
                locationPath, locationType, quantity, unit,
                itemPackagingId, packagingCode, packagingBarcode, packagingSelectionSource,
                standardCost, unitCost, totalAmount, state, description, headerStatus,
                companyId, createDate, createBy, modifiedDate, updateBy, version, status
        );
    }

    /**
     * Projection cấp dòng có liên kết lệnh sản xuất, dùng cho GR/GI/ADJ.
     */
    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long prdOrdId, String prdOrdCode,
                             Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
                             Long selectedLotCatalogId,
                             Long itemId, String itemCode, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType,
                             String transaction,
                             Instant transDate, Long siteId, String siteCode, Long warehouseId, String warehouseCode,
                             String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationCode, String locationPath, String locationType,
                             BigDecimal quantity, String unit,
                             Long itemPackagingId, String packagingCode, String packagingBarcode,
                             String packagingSelectionSource,
                             BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount, String state,
                             String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this(id, code, type, refId, refCode, refHeaderCode,
                invHeaderId, lotId, lotCode, useManualLot, selectedLotCatalogId,
                itemId, itemCode, unitBase, shelfLife, pricingMethod, transCode, transType,
                transaction, transDate, siteId, siteCode, warehouseId, warehouseCode,
                credit, debit, coaId, sobId, locationId, locationCode, locationPath,
                locationType, quantity, unit, itemPackagingId, packagingCode,
                packagingBarcode, packagingSelectionSource, standardCost, unitCost,
                totalAmount, state, description, headerStatus, companyId, createDate,
                createBy, modifiedDate, updateBy, version, status);
        this.prdOrdId = prdOrdId;
        this.prdOrdCode = prdOrdCode;
    }

    /**
     * Projection đầy đủ dành riêng cho TRANSFER. Thứ tự tham số phải được cập nhật
     * đồng bộ với SELECT NEW của query Transfer trong InvTransactionRepo.
     */
    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
                             Long selectedLotCatalogId,
                             Long itemId, String itemCode, String itemName, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType,
                             String transaction,
                             Instant transDate,
                             Long siteId, String siteCode, String siteName,
                             Long warehouseId, String warehouseCode, String warehouseName,
                             String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationCode, String locationName,
                             Long toSiteId, String toSiteCode, String toSiteName,
                             Long toWarehouseId, String toWarehouseCode, String toWarehouseName,
                             Long toLocationId, String toLocationCode, String toLocationName,
                             String locationPath, String locationType,
                             BigDecimal quantity, String unit,
                             Long itemPackagingId, String packagingCode, String packagingBarcode,
                             String packagingSelectionSource,
                             BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount, String state,
                             String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.refHeaderCode = refHeaderCode;
        // Projection legacy khong them tham so de giu tuong thich SDK; AUDIT co lien ket dong ro rang.
        if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(type)
                && refId != null && refHeaderCode != null && !refHeaderCode.isBlank()) {
            this.refType = "AUDIT";
            this.auditDetailId = refId;
        }
        this.invHeaderId = invHeaderId;
        setLotId(lotId);
        this.lotCode = lotCode;
        this.useManualLot = useManualLot;
        this.selectedLotCatalogId = selectedLotCatalogId;
        setItemId(itemId);
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.unitBase = unitBase;
        this.shelfLife = shelfLife;
        this.pricingMethod = pricingMethod;
        this.transCode = transCode;
        this.transType = transType;
        this.transaction = transaction;
        this.transDate = transDate;
        setSiteId(siteId);
        this.siteCode = siteCode;
        this.siteName = siteName;
        setWarehouseId(warehouseId);
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.credit = credit;
        this.debit = debit;
        this.coaId = coaId;
        this.sobId = sobId;
        setLocationId(locationId);
        this.locationCode = locationCode;
        this.locationName = locationName;
        this.toSiteId = toSiteId;
        this.toSiteCode = toSiteCode;
        this.toSiteName = toSiteName;
        this.toWarehouseId = toWarehouseId;
        this.toWarehouseCode = toWarehouseCode;
        this.toWarehouseName = toWarehouseName;
        this.toLocationId = toLocationId;
        this.toLocationCode = toLocationCode;
        this.toLocationName = toLocationName;
        this.locationPath = locationPath;
        this.locationType = locationType;
        this.quantity = quantity;
        this.unit = unit;
        this.itemPackagingId = itemPackagingId;
        this.packagingCode = packagingCode;
        this.packagingBarcode = packagingBarcode;
        this.packagingSelectionSource = packagingSelectionSource;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.state = state;
        this.description = description;
        this.headerStatus = headerStatus;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
                             Long selectedLotCatalogId,
                             Long itemId, String itemCode, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType,
                             String transaction,
                             Instant transDate, Long siteId, String siteCode, Long warehouseId, String warehouseCode,
                             String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationCode, String locationPath, String locationType,
                             BigDecimal quantity, String unit,
                             Long itemPackagingId, String packagingCode, String packagingBarcode,
                             String packagingSelectionSource,
                             BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount, String state,
                             String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status,
                             Instant manufacturedAt, Instant expiredAt, Map<String, Object> data) {
        this(id, code, type, refId, refCode, refHeaderCode, invHeaderId, lotId, lotCode, useManualLot,
                selectedLotCatalogId, itemId, itemCode, unitBase, shelfLife, pricingMethod, transCode, transType,
                transaction, transDate, siteId, siteCode, warehouseId, warehouseCode, credit, debit, coaId, sobId,
                locationId, locationCode, locationPath, locationType, quantity, unit, itemPackagingId, packagingCode,
                packagingBarcode, packagingSelectionSource, standardCost, unitCost, totalAmount, state, description,
                headerStatus, companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.manufacturedAt = manufacturedAt;
        this.expiredAt = expiredAt;
        this.setData(data == null ? null : new LinkedHashMap<>(data));
    }

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long prdOrdId, String prdOrdCode,
                             Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
                             Long selectedLotCatalogId,
                             Long itemId, String itemCode, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType,
                             String transaction,
                             Instant transDate, Long siteId, String siteCode, Long warehouseId, String warehouseCode,
                             String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationCode, String locationPath, String locationType,
                             BigDecimal quantity, String unit,
                             Long itemPackagingId, String packagingCode, String packagingBarcode,
                             String packagingSelectionSource,
                             BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount, String state,
                             String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status,
                             Instant manufacturedAt, Instant expiredAt, Map<String, Object> data) {
        this(id, code, type, refId, refCode, refHeaderCode, prdOrdId, prdOrdCode, invHeaderId, lotId, lotCode,
                useManualLot, selectedLotCatalogId, itemId, itemCode, unitBase, shelfLife, pricingMethod, transCode,
                transType, transaction, transDate, siteId, siteCode, warehouseId, warehouseCode, credit, debit, coaId,
                sobId, locationId, locationCode, locationPath, locationType, quantity, unit, itemPackagingId,
                packagingCode, packagingBarcode, packagingSelectionSource, standardCost, unitCost, totalAmount, state,
                description, headerStatus, companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.manufacturedAt = manufacturedAt;
        this.expiredAt = expiredAt;
        this.setData(data == null ? null : new LinkedHashMap<>(data));
    }

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long invHeaderId, Long lotId, String lotCode, Boolean useManualLot,
                             Long selectedLotCatalogId,
                             Long itemId, String itemCode, String itemName, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType,
                             String transaction,
                             Instant transDate,
                             Long siteId, String siteCode, String siteName,
                             Long warehouseId, String warehouseCode, String warehouseName,
                             String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationCode, String locationName,
                             Long toSiteId, String toSiteCode, String toSiteName,
                             Long toWarehouseId, String toWarehouseCode, String toWarehouseName,
                             Long toLocationId, String toLocationCode, String toLocationName,
                             String locationPath, String locationType,
                             BigDecimal quantity, String unit,
                             Long itemPackagingId, String packagingCode, String packagingBarcode,
                             String packagingSelectionSource,
                             BigDecimal standardCost, BigDecimal unitCost, BigDecimal totalAmount, String state,
                             String description,
                             Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status,
                             Instant manufacturedAt, Instant expiredAt, Map<String, Object> data) {
        this(id, code, type, refId, refCode, refHeaderCode, invHeaderId, lotId, lotCode, useManualLot,
                selectedLotCatalogId, itemId, itemCode, itemName, unitBase, shelfLife, pricingMethod, transCode,
                transType, transaction, transDate, siteId, siteCode, siteName, warehouseId,
                warehouseCode, warehouseName, credit, debit, coaId, sobId, locationId, locationCode, locationName,
                toSiteId, toSiteCode, toSiteName, toWarehouseId, toWarehouseCode, toWarehouseName, toLocationId,
                toLocationCode, toLocationName, locationPath, locationType, quantity, unit, itemPackagingId,
                packagingCode, packagingBarcode, packagingSelectionSource, standardCost, unitCost, totalAmount, state,
                description, headerStatus, companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.manufacturedAt = manufacturedAt;
        this.expiredAt = expiredAt;
        this.setData(data == null ? null : new LinkedHashMap<>(data));
    }

    public static BigDecimal getTotalAmount(String transaction, InvTransactionDTO dto) {
        BigDecimal quantity = Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO);

        BigDecimal unitCost =
                Optional.ofNullable(dto.getUnitCost()).orElse(BigDecimal.ZERO);

        BigDecimal totalAmount =
                Optional.ofNullable(dto.getTotalAmount()).orElse(BigDecimal.ZERO);

        // GR + NO_COST + unitCost = 0 → giu nguyen
        if (ApplicationConstants.TransactionType.GR.getValue().equals(transaction)
                && ApplicationConstants.PricingMethod.NO_COST.getValue().equals(dto.getPricingMethod())
                && unitCost.compareTo(BigDecimal.ZERO) == 0) {
            return totalAmount;
        }

        if (quantity.compareTo(BigDecimal.ZERO) == 0) {
            return totalAmount;
        }

        return quantity.multiply(unitCost);
    }

    public static InvTransactionDTO create(RequestContext context, String transaction, InvTransactionDTO dto) {
        Long id = (ObjectUtils.isNotEmpty(dto.getRefCode()) || ObjectUtils.isEmpty(dto.getId()))
                ? SnowflakeId.getInstance().nextId()
                : dto.getId();

        Instant now = context.getRequestTime();

        return InvTransactionDTO.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(now)
                .modifiedDate(now)
                .status(Constants.ENTITY_ACTIVE)
                .invHeaderId(dto.getInvHeaderId())
                .refId(dto.getRefId())
                .refCode(dto.getRefCode())
                .refHeaderCode(dto.getRefHeaderCode())
                .refType(dto.getRefType())
                .pickingExecutionId(dto.getPickingExecutionId())
                .prdOrdId(dto.getPrdOrdId())
                .prdOrdCode(dto.getPrdOrdCode())
                .lotCode(dto.getLotCode())
                .lotId(dto.getLotId())
                .useManualLot(dto.getUseManualLot())
                .selectedLotCatalogId(dto.getSelectedLotCatalogId())
                .itemCode(dto.getItemCode())
                .itemId(dto.getItemId())
                .pricingMethod(ApplicationConstants.PricingMethod.canonicalValue(dto.getPricingMethod()))
                .siteCode(dto.getSiteCode())
                .siteId(dto.getSiteId())
                .warehouseCode(dto.getWarehouseCode())
                .warehouseId(dto.getWarehouseId())
                .toSiteCode(dto.getToSiteCode())
                .toSiteId(dto.getToSiteId())
                .toWarehouseCode(dto.getToWarehouseCode())
                .toWarehouseId(dto.getToWarehouseId())
                .toLocationCode(dto.getToLocationCode())
                .toLocationId(dto.getToLocationId())
                .credit(dto.getCredit())
                .debit(dto.getDebit())
                .coaId(dto.getCoaId())
                .sobId(dto.getSobId())
                .locationCode(dto.getLocationCode())
                .locationId(dto.getLocationId())
                .locationPath(dto.getLocationPath())
                .locationType(dto.getLocationType())
                .quantity(dto.getQuantity())
                .receiptOrderQuantity(dto.getReceiptOrderQuantity())
                .unit(dto.getUnit())
                .baseQuantity(dto.getBaseQuantity())
                .unitBase(dto.getUnitBase())
                .itemPackagingId(dto.getItemPackagingId())
                .packagingCode(dto.getPackagingCode())
                .packagingBarcode(dto.getPackagingBarcode())
                .packagingSelectionSource(dto.getPackagingSelectionSource())
                .standardCost(dto.getStandardCost())
                .unitCost(dto.getUnitCost())
                .totalAmount(getTotalAmount(transaction, dto))
                .costVarianceAmount(dto.getCostVarianceAmount())
                .adjustDiffAmount(dto.getAdjustDiffAmount())
                .state(dto.getState())
                .description(dto.getDescription())
                .manufacturedAt(dto.getManufacturedAt()).expiredAt(dto.getExpiredAt())
                .data(dto.getData())
                .isDiscountItem(dto.getIsDiscountItem())
                .isNew(true)
                .build();
    }

    public void update(RequestContext context, String transaction, InvTransactionDTO dto) {
        Instant now = context.getRequestTime();

        boolean itemChanged = !Objects.equals(this.itemId, dto.getItemId());
        this.itemCode = dto.getItemCode();
        this.itemId = dto.getItemId();
        // Snapshot chỉ được lấy lại khi đổi sang Item khác hoặc dữ liệu cũ đang thiếu.
        if (itemChanged || this.pricingMethod == null) {
            this.pricingMethod = ApplicationConstants.PricingMethod.canonicalValue(dto.getPricingMethod());
        }
        this.siteCode = dto.getSiteCode();
        this.siteId = dto.getSiteId();
        this.warehouseCode = dto.getWarehouseCode();
        this.warehouseId = dto.getWarehouseId();
        this.toSiteCode = dto.getToSiteCode();
        this.toSiteId = dto.getToSiteId();
        this.toWarehouseCode = dto.getToWarehouseCode();
        this.toWarehouseId = dto.getToWarehouseId();
        this.toLocationCode = dto.getToLocationCode();
        this.toLocationId = dto.getToLocationId();
        this.locationCode = dto.getLocationCode();
        this.locationId = dto.getLocationId();
        this.lotCode = dto.getLotCode();
        this.lotId = dto.getLotId();
        this.useManualLot = dto.getUseManualLot();
        this.selectedLotCatalogId = dto.getSelectedLotCatalogId();
        this.locationPath = dto.getLocationPath();
        this.locationType = dto.getLocationType();
        this.quantity = dto.getQuantity();
        if (dto.getReceiptOrderQuantity() != null) {
            this.receiptOrderQuantity = dto.getReceiptOrderQuantity();
        }
        this.baseQuantity = dto.getBaseQuantity();
        this.unitBase = dto.getUnitBase();
        this.debit = dto.getDebit();
        this.credit = dto.getCredit();
        this.coaId = dto.getCoaId();
        this.sobId = dto.getSobId();
        this.unit = dto.getUnit();
        if (itemChanged || this.standardCost == null) {
            this.standardCost = dto.getStandardCost();
        }
        this.itemPackagingId = dto.getItemPackagingId();
        this.packagingCode = dto.getPackagingCode();
        this.packagingBarcode = dto.getPackagingBarcode();
        this.packagingSelectionSource = dto.getPackagingSelectionSource();
        this.unitCost = dto.getUnitCost();
        this.totalAmount = getTotalAmount(transaction, dto);
        this.costVarianceAmount = dto.getCostVarianceAmount();
        this.adjustDiffAmount = dto.getAdjustDiffAmount();
        this.state = dto.getState();
        this.description = dto.getDescription();
        this.manufacturedAt = dto.getManufacturedAt();
        this.expiredAt = dto.getExpiredAt();
        this.setData(dto.getData());
        this.prdOrdId = dto.getPrdOrdId();
        this.prdOrdCode = dto.getPrdOrdCode();
        if (dto.getPickingExecutionId() != null) {
            this.refId = dto.getRefId();
            this.refCode = dto.getRefCode();
            this.refHeaderCode = dto.getRefHeaderCode();
        }
        this.refType = dto.getRefType();
        this.pickingExecutionId = dto.getPickingExecutionId();
        if (dto.getIsDiscountItem() != null) {
            this.isDiscountItem = dto.getIsDiscountItem();
        }
        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(now);
        this.setNew(false);
    }
}
