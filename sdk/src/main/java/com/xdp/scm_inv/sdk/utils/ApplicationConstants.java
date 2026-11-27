package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.BusinessState;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.MessageContext;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

public class ApplicationConstants extends Constants {

    public static final String GR_PO_SOURCE_CODE = "grPoSourceCode";
    public static final String GR_PO_SYNC_AUTO = "grPoSyncAuto";
    public static final String GR_PO_MANUAL = "grPoManual";
    public static final String GR_PO_LOCK_NAMESPACE = "scm-inv:gr-po:";

    // Status Business
    public static final int STATUS_ACTIVE = 1;
    public static final int STATUS_INACTIVE = 0;

    // Site Config Warehouse or Location
    public static final String SITE_CONFIG_WAREHOUSE = "warehouse";
    public static final String SITE_CONFIG_LOCATION = "location";

    public static final String VIET_DIACRITICS = "AÀẢÃÁẠĂẰẲẴẮẶÂẦẨẪẤẬEÈẺẼÉẸÊỀỂỄẾỆIÌỈĨÍỊOÒỎÕÓỌÔỒỔỖỐỘƠỜỞỠỚỢUÙỦŨÚỤƯỪỬỮỨỰYỲỶỸÝĐaàảãáạăằẳẵắặâầẩẫấậeèẻẽéẹêềểễếệiìỉĩíịoòỏõóọôồổỗốộơờởỡớợuùủũúụưừửữứựyỳỷỹýđ";
    public static final String VIET_ALPHABETS = "aaaaaaaaaaaaaaaaaaeeeeeeeeeeeeiiiiiioooooooooooooooooouuuuuuuuuuuuyyyyydaaaaaaaaaaaaaaaaaaeeeeeeeeeeeeiiiiiioooooooooooooooooouuuuuuuuuuuuyyyyyd";

    public static final BigDecimal EPSILON = new BigDecimal("0.0001");

    // Status Workflow
    public static final Integer STATUS_APPROVED = 1;
    public static final Integer STATUS_PENDING = 2;
    public static final Integer STATUS_REJECTED = 3;
    public static final Integer STATUS_CANCELLED = 4;
    public static final Integer STATUS_NEW = 5;
    public static final Integer STATUS_RE_OPEN = 6;
    public static final Integer STATUS_EXPIRED = 7;
    public static final Integer STATUS_REQUEST = 8;

    public static final Set<Integer> LIST_STATUS_WORKFLOW = Set.of(
            STATUS_APPROVED,
            STATUS_PENDING,
            STATUS_REJECTED,
            STATUS_CANCELLED,
            STATUS_NEW,
            STATUS_RE_OPEN
    );

    public static final Set<Integer> ALLOW_STATUS = Set.of(STATUS_NEW, STATUS_PENDING, STATUS_APPROVED);

    public enum STATE {
        INIT, PENDING, CANCELED, REJECTED, APPROVED, ERROR, NEW, PROCESSED
    }

    @Getter
    @AllArgsConstructor
    public enum CommonStatus {
        APPROVED(1, ValidationCode.field_status_approved),
        PENDING(2, ValidationCode.field_status_pending),
        REJECTED(3, ValidationCode.field_status_rejected),
        CANCELLED(4, ValidationCode.field_status_canceled),
        NEW(5, ValidationCode.field_status_new);

        private final int code;
        private final ApplicationConstants.ValidationCode text;

        private static final Map<Integer, CommonStatus> MAP =
                Arrays.stream(values())
                        .collect(Collectors.toMap(CommonStatus::getCode, e -> e));

        public static String toText(Integer code) {
            if (code == null)
                return StringUtils.EMPTY;
            CommonStatus st = MAP.get(code);
            return st != null ? MessageContext.getMessage(st.getText().msg) : StringUtils.EMPTY;
        }
    }

    @Getter
    public enum Application {
        scm_inv_service("scm-inv-service"),
        scm_po_service("scm-po-service"),
        scm_so_service("scm-so-service"),
        scm_invoice_service("scm-invoice-service"),
        // Chứng từ kho tạo từ phiếu yêu cầu nhập/xuất kho của mrp-service (refType = MRP-INV-REQ)
        mrp_service("mrp-service"),
        // Chứng từ kho tạo từ phiếu yêu cầu nhập/xuất kho của maintenance-service (refType = MAINT-INV-REQ)
        maintenance_service("maintenance-service"),
        pos("pos");

        private final String value;

        Application(String value) {
            this.value = value;
        }

        public static Application fromValue(String value) {
            for (Application application : Application.values()) {
                if (application.getValue().equals(value)) {
                    return application;
                }
            }
            throw new BusinessException("Không tìm thấy Application cho giá trị: " + value);
        }
    }

    @Getter
    public enum AccountType {
        DEBIT(1),
        CREDIT(2);

        private final Integer value;

        AccountType(Integer value) {
            this.value = value;
        }

        public static AccountType fromValue(Integer value) {
            for (AccountType type : AccountType.values()) {
                if (type.getValue().equals(value)) {
                    return type;
                }
            }
            throw new BusinessException(ValidationCode.account_type_not_found);
        }

    }

    @Getter
    public enum PricingMethod {
        NO_COST("NO_COST"), // Khong tinh gia
        STANDARD_COST("STANDARD_COST"), // Gia tieu chuan
        LOT("LOT"), // Dich danh
        MANUAL_SPECIFIC_COST("MANUAL_SPECIFIC_COST"), // Dich danh - gia von thu cong
        MOVING_AVERAGE("MOVING_AVERAGE"), // Binh quan gia quyen lien hoan
        AVERAGE_PERIOD("AVERAGE_PERIOD"), // Trung binh, Binh quan gia quyen theo thang
        FIFO("FIFO"), // Nhap truoc xuat truoc
        LIFO("LIFO"), // Nhap sau xuat truoc
        FEFO("FEFO"); // Het han truoc xuat truoc

        private final String value;

        PricingMethod(String value) {
            this.value = value;
        }

        public static PricingMethod fromValue(String value) {
            String normalized = normalize(value);
            for (PricingMethod pricingMethod : PricingMethod.values()) {
                if (pricingMethod.getValue().equals(normalized)) {
                    return pricingMethod;
                }
            }
            throw new BusinessException("Không tìm thấy Pricing Method cho giá trị: " + value);
        }

        /**
         * Chỉ chuẩn hóa định dạng; không ánh xạ hoặc chấp nhận mã phương pháp cũ.
         */
        public static String canonicalValue(String value) {
            String normalized = normalize(value);
            if (normalized == null || normalized.isEmpty()) {
                return normalized;
            }
            for (PricingMethod pricingMethod : PricingMethod.values()) {
                if (pricingMethod.value.equals(normalized)) {
                    return pricingMethod.value;
                }
            }
            return normalized;
        }

        public static boolean isSupported(String value) {
            String canonical = canonicalValue(value);
            for (PricingMethod pricingMethod : PricingMethod.values()) {
                if (pricingMethod.value.equals(canonical)) {
                    return true;
                }
            }
            return false;
        }

        public static boolean isAverage(String value) {
            return MOVING_AVERAGE.value.equals(canonicalValue(value));
        }

        public static boolean isStandardCost(String value) {
            return STANDARD_COST.value.equals(canonicalValue(value));
        }

        public static boolean isAveragePeriod(String value) {
            return AVERAGE_PERIOD.value.equals(canonicalValue(value));
        }

        public static boolean isManualSpecificCost(String value) {
            return MANUAL_SPECIFIC_COST.value.equals(canonicalValue(value));
        }

        /**
         * Các phương pháp bắt buộc người dùng chỉ định chính xác lô xuất.
         */
        public static boolean isSpecificLotSelection(String value) {
            String canonical = canonicalValue(value);
            return LOT.value.equals(canonical) || MANUAL_SPECIFIC_COST.value.equals(canonical);
        }

        private static String normalize(String value) {
            return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
        }
    }

    /**
     * Mã phương thức HSD dùng chung; entity/DTO lưu String để map trực tiếp với DB/JSON.
     * MANUAL là nhập ngày HSD trực tiếp, độc lập với cơ chế chọn mã lô thủ công.
     */
    public static final class ExpiryCalculationMethod {
        public static final String MANUFACTURE_DATE = "MANUFACTURE_DATE";
        public static final String TRANSACTION_DATE = "TRANSACTION_DATE";
        public static final String MANUAL = "MANUAL";

        private ExpiryCalculationMethod() {
        }

        /** Chuẩn hóa input; caller vẫn phải kiểm tra mã có được hỗ trợ trước khi lưu/tính ngày. */
        public static String canonicalValue(String value) {
            return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
        }

        /** Kiểm tra mã chuẩn, không tự ánh xạ mã lạ sang một công thức mặc định. */
        public static boolean isSupported(String value) {
            return MANUFACTURE_DATE.equals(value) || TRANSACTION_DATE.equals(value) || MANUAL.equals(value);
        }

        /** Chỉ hai phương thức công thức mới yêu cầu số ngày HSD nguyên dương. */
        public static boolean isFormula(String value) {
            return MANUFACTURE_DATE.equals(value) || TRANSACTION_DATE.equals(value);
        }
    }

    public enum ReaderType {
        excel, rest, list
    }

    public enum LotSplitType {
        UNIT,      // Tách theo số lượng cụ thể
        PERCENT    // Tách theo tỷ lệ phần trăm
    }

    public enum LotCatalogState {
        DRAFT,
        ACTIVE,
        CLOSED,
        INACTIVE
    }

    public enum LotBindingLevel {
        WAREHOUSE,
        LOCATION
    }

    public enum AuditRole {
        admin, member
    }


    /**
     * INIT: khởi tạo ,
     * PENDDING: chờ,
     * MISSING: thiếu ,
     * MATCH: Đủ ,
     * EXCESS: Thừa
     */
    public enum AuditState {
        INIT,
        PENDDING,
        MISSING,
        MATCH,
        EXCESS
    }

    /**
     * GR - Goods Receipt Phiếu nhập kho
     * GR-DIRECT - Nhập kho trực tiếp không tham chiếu chứng từ
     * GR-PO - Nhập kho từ đơn mua hàng -> lấy giá từ PO
     * GR-PROD - Nhập kho thành phẩm/BTP từ sản xuất
     * GR-RETURN Nhập kho từ khách hàng trả lại
     * GR-SUB  Nhập kho TP/BTP/Vật tư sau gia công
     * GR-ICR Nhập kho từ mua nội bộ
     */
    public enum GR {
        DIRECT, PO, PROD, RETURN, SUB, ICR
    }

    /**
     * Legacy transfer subtype retained for historical and WMS compatibility.
     */
    public enum TRN {
        IN
    }

    @Getter
    public enum AdjustType {
        IN("IN"), // Kiem ke
        AUDIT("AUDIT"), // Kiem ke
        DIRECT("DIRECT"), // Truc tiep
        INVOICE("INVOICE"); // Hoa don

        private final String value;

        AdjustType(String value) {
            this.value = value;
        }

        public static AdjustType fromValue(String value) {
            for (AdjustType adjustType : AdjustType.values()) {
                if (adjustType.getValue().equalsIgnoreCase(value)) {
                    return adjustType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Adjust Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum AdjustmentType {
        ADJ_IN("ADJ-IN") {
            @Override
            public void validate(BigDecimal diffQty) {
                if (diffQty.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException(ValidationCode.transaction_validate_adjust_decrease);
                }
            }
        },
        ADJ_OUT("ADJ-OUT") {
            @Override
            public void validate(BigDecimal diffQty) {
                if (diffQty.compareTo(BigDecimal.ZERO) >= 0) {
                    throw new BusinessException(ValidationCode.transaction_validate_adjust_increase);
                }
            }
        };

        private final String code;

        AdjustmentType(String code) {
            this.code = code;
        }

        public abstract void validate(BigDecimal diffQty);

        public static Optional<AdjustmentType> fromCode(String code) {
            return Arrays.stream(values())
                    .filter(t -> t.code.equals(code))
                    .findFirst();
        }
    }

    /**
     * Luồng phê duyệt khi phê duyệt thì tính toán lại item warehouse quantity so = quantity so - quantity trên item transaction
     * tính toán lại SO khi Phiếu bị hủy hoặc expired date
     * GI - Goods Issues Phiếu xuất kho
     * GI-CHANGE    - Xuất đổi mã vật tư
     * GI-COST      - Xuất kho chi phí nội bộ
     * GI-DIS       - Xuất hàng hủy
     * GI-FA        - Xuất sửa chữa tài sản cố định (tăng nguyên giá)
     * GI-ICR       - Xuất kho từ bán hàng nội bộ
     * GI-PROD      - Xuất NVL sản xuất
     * GI-PROJ      - Xuất kho hạng mục dự án
     * GI-RETURN    - Xuất kho trả hàng cho NCC
     * GI-SFG       - Xuất bán thành phẩm sản xuất
     * GI-SO        - Xuất kho từ đơn bán hàng (SO)
     * GI-SUB       - Xuất NVL đi gia công
     * GI-TOOL      - Xuất CCDC đi sử dụng
     */
    public enum GI {
        DIS, FA, ICR, PROD, PROJ, RET, SFG, SO, SUB, TOOL, COST, CHANGE
    }

    public enum LogSyncDataStatus {
        APPROVED, ERROR, INIT, SUCCESS
    }

    @Schema(description = "Nguon phat sinh thay doi cau hinh quy doi")
    public enum ItemExchangeHistorySource {
        UI_API,
        ITEM_IMPORT,
        MD_SYNC,
        DATA_MIGRATION,
        SYSTEM_REPAIR
    }

    @Schema(description = "Hanh dong lich su quy doi: SNAPSHOT ghi cau hinh, DELETE ghi xoa vat ly")
    public enum ItemExchangeHistoryAction {
        SNAPSHOT,
        DELETE
    }

    public enum CategoryType {
        attribute
    }

    @Getter
    public enum TransactionType {
        ODOO("ODOO"),
        LOT("LOT"),
        GI("GI"),
        GR("GR"),
        DO("DO"),
        INV_GR("INV-GR"),
        INV_GI("INV-GI"),
        ADJ("ADJ"),
        ADJ_IN("ADJ-IN"),
        ADJ_OUT("ADJ-OUT"),
        TRN("TRN"),
        INV_TRN("INV-TRN"),
        TRANSFER("TRANSFER"),
        // Mua hang
        GR_PO("GR-PO"), // Nhap hang ve kho
        GI_RET("GI-RET"), // Tra hang ve kho
        // Ban hang
        GI_SO("GI-SO"), // Xuat ban hang
        GI_POS("GI-POS"), // Xuat ban hang POS
        SI("SI"), // Xuat kho ban hang
        SR("SR"), // Nhap hang ban tra lai
        // bán hàng POS có dùng thêm cá loại sau
        GI_MATERIAL("GI-MATERIAL"), //Xuất NVL theo BOM
        GR_MATERIAL("GR-MATERIAL"), // Nhap tra NVL san xuat
        GI_SEMI("GI-SEMI"), //Xuất thành phẩm sau sản xuất
        GR_PROD("GR-PROD"); // nhập kho TP/BTP san xuat

        private final String value;

        TransactionType(String value) {
            this.value = value;
        }

        public static TransactionType fromValue(String value) {
            for (TransactionType type : TransactionType.values()) {
                if (type.getValue().equalsIgnoreCase(value)) {
                    return type;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Transfer Type cho giá trị: " + value);
        }

        // Nhập kho thực sự (tăng tồn site): GR thuần, GR từ PO, trả hàng GI, hàng bán trả lại, điều chỉnh tăng, nhập TP/BTP sản xuất
        public static final List<String> INBOUND_TYPES = List.of(
                GR.getValue(), GR_PO.getValue(), GI_RET.getValue(), SR.getValue(), ADJ_IN.getValue(), GR_PROD.getValue(), GR_MATERIAL.getValue()
        );

        // Xuất kho thực sự (giảm tồn site): GI thuần, GI từ SO, SI, điều chỉnh giảm, xuất NVL BOM, xuất TP sau sản xuất
        public static final List<String> OUTBOUND_TYPES = List.of(
                GI.getValue(), GI_SO.getValue(), GI_POS.getValue(), SI.getValue(), ADJ_OUT.getValue(), GI_MATERIAL.getValue(), GI_SEMI.getValue()
        );

        // Điều chuyển kho (xử lý riêng)
        public static final List<String> TRANSFER_TYPES = List.of(
                TRN.getValue(), TRANSFER.getValue()
        );
    }

    /**
     * Loai dong tham chieu giua giao dich kho da ghi so va lenh san xuat.
     */
    @Getter
    public enum PrdInvRefFlowType {
        MATERIAL_ISSUE("MATERIAL_ISSUE"),
        MATERIAL_RETURN("MATERIAL_RETURN"),
        PRODUCT_RECEIPT("PRODUCT_RECEIPT");

        private final String value;

        PrdInvRefFlowType(String value) {
            this.value = value;
        }
    }

    /**
     * Dau vao ledger: dong goc hoac dong dao khi huy chung tu.
     */
    @Getter
    public enum PrdInvRefEntryType {
        NORMAL("NORMAL"),
        REVERSAL("REVERSAL");

        private final String value;

        PrdInvRefEntryType(String value) {
            this.value = value;
        }
    }

    @Getter
    public enum RefType {
        DOCUMENT_REPOST("DOCUMENT-REPOST"),
        DOCUMENT_CANCEL("DOCUMENT-CANCEL");

        private final String value;

        RefType(String value) {
            this.value = value;
        }

        public static RefType fromValue(String value) {
            for (RefType refType : RefType.values()) {
                if (refType.getValue().equalsIgnoreCase(value)) {
                    return refType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Ref Type cho giá trị: " + value);
        }
    }


    public enum Command {
        INCREASE, DECREASE
    }

    /**
     * CREATE - Tạo lô mới
     * MERGE - Gộp lô
     * SPLIT - Tách lô
     * TRANSFER - Điều chuyển từ lô tới lô
     * CLOSE - Đóng lô
     * ADJUSTMENT - Điều chỉnh lô
     * PICK - Lấy hàng từ lô (xuất kho)
     */
    public enum LotAction {
        CREATE, MERGE, SPLIT, TRANSFER, CLOSE, ADJUSTMENT, PICK, ADJ
    }


    /**
     * common - quy tắc sinh mã chung
     * per_object - quy tắc cho từng đối tượng
     */
    public enum SequencePolicy {
        common, per_object
    }

    public enum SequenceReset {
        daily, none, over_max_sequence
    }

    @Getter
    public enum TransferType {
        SOURCE("source"), // Nguon
        TARGET("target"); // Dich

        private final String value;

        TransferType(String value) {
            this.value = value;
        }

        public static TransferType fromValue(String value) {
            for (TransferType transferType : TransferType.values()) {
                if (transferType.getValue().equalsIgnoreCase(value)) {
                    return transferType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Transfer Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum WarehouseType {
        WAREHOUSE("warehouse", "zone"),
        ZONE("zone", "rack"),
        RACK("rack", "row"),
        ROW("row", null);

        private final String value;
        private final String childValue;

        WarehouseType(String value, String childValue) {
            this.value = value;
            this.childValue = childValue;
        }

        public boolean canHaveChild() {
            return childValue != null;
        }

        public boolean isValidChild(String childType) {
            return childValue != null && childValue.equalsIgnoreCase(childType);
        }

        public boolean allowType(WarehouseType newType) {
            WarehouseType current = this;
            while (current != null) {
                if (current == newType) {
                    return true;
                }
                current = current.getParent();
            }
            return false;
        }

        public WarehouseType getParent() {
            for (WarehouseType type : WarehouseType.values()) {
                if (type.childValue != null &&
                        type.childValue.equalsIgnoreCase(this.value)) {
                    return type;
                }
            }
            return null;
        }

        public static WarehouseType fromValue(String value) {
            if (value == null || value.isBlank()) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type
                );
            }

            for (WarehouseType type : WarehouseType.values()) {
                if (type.value.equalsIgnoreCase(value)) {
                    return type;
                }
            }

            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type
            );
        }
    }

    @Getter
    public enum Symbol {
        SLASH("/", "slash"),
        COLON(":", "colon"),
        SEMICOLON(";", "semicolon"),
        DOT(".", "dot"),
        COMMA(",", "comma"),
        HASHTAG("#", "hashtag"),
        HYPHEN("-", "hyphen");

        private final String value;
        private final String name;

        Symbol(String value, String name) {
            this.value = value;
            this.name = name;
        }

        public static Symbol fromValue(String value) {
            for (Symbol s : values()) {
                if (s.value.equals(value)) return s;
            }
            throw new IllegalArgumentException("Không tìm thấy Symbol cho giá trị: " + value);
        }
    }

    public enum AttachmentAction {
        fill, toPdf, topdf
    }

    public enum Permission {
        READ_ONLY,
        READ_GROUP
    }

    @Getter
    public enum ItemType {
        item("item"), // Hang hoa
        asset("asset"), // Tai san
        service("service"), // Dich vu / Chi phi
        raw_material("raw_material"), // Nguyen vat lieu
        semi_finished("semi_finished"), // Ban thanh pham
        finished_goods("finished_goods"), // Thanh pham
        tools_equipment("tools_equipment"); // Cong cu, dung cu

        private final String value;

        ItemType(String value) {
            this.value = value;
        }

        public static boolean isStock(String value) {
            if (value == null) {
                return false;
            }
            return item.value.equalsIgnoreCase(value)
                    || semi_finished.value.equalsIgnoreCase(value)
                    || raw_material.value.equalsIgnoreCase(value)
                    || tools_equipment.value.equalsIgnoreCase(value)
                    || finished_goods.value.equalsIgnoreCase(value);
        }

        public static boolean isNonInventory(String value) {
            return value != null && (asset.value.equalsIgnoreCase(value.trim())
                    || service.value.equalsIgnoreCase(value.trim()));
        }

        public static ItemType fromValue(String value) {
            if (StringUtils.isBlank(value)) {
                return null;
            }
            for (ItemType itemType : ItemType.values()) {
                if (itemType.getValue().equalsIgnoreCase(value)) {
                    return itemType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Item Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum EntityType {
        inv_header("inv_header"), // Phieu nhap kho
        inv_transaction("inv_transaction"), // Giao dich kho
        inv_audit("inv_audit"), // Kiem ke
        lot("lot"), // Lo
        item("item"), // Hang hoa
        serial("serial"), // Serial
        wms_request_header("wms_request_header"),
        inv_request_header("wms_request_header"), // Phieu yeu cau nhap kho
        wms_task("wms_task"), // Logistical Task WMS
        attribute_define("attribute_define"),
        average_update_history("average_update_history"),
        category("category"),
        co_element("co_element"),
        code_generator("code_generator"),
        common_sync_error_log("common_sync_error_log"),
        config("config"),
        do_details("do_details"),
        do_header("do_header"),
        do_header_log("do_header_log"),
        do_payment("do_payment"),
        inv_accounting("inv_accounting"),
        inv_audit_detail("inv_audit_detail"),
        inv_ref_usage("inv_ref_usage"),
        involve("involve"),
        item_attribute("item_attribute"),
        item_exchange("item_exchange"),
        item_location("item_location"),
        item_location_history("item_location_history"),
        item_packaging("item_packaging"),
        item_site("item_site"),
        item_site_history("item_site_history"),
        item_standard_cost_history("item_standard_cost_history"),
        item_warehouse("item_warehouse"),
        item_warehouse_allocation("item_warehouse_allocation"),
        item_warehouse_history("item_warehouse_history"),
        job_execution_log("job_execution_log"),
        log_sync_data("log_sync_data"),
        lot_binding("lot_binding"),
        lot_catalog("lot_catalog"),
        lot_history("lot_history"),
        lot_master("lot_master"),
        lot_transaction("lot_transaction"),
        period_stats("period_stats"),
        po_receiving_balance("po_receiving_balance"),
        pricing_config("pricing_config"),
        pricing_config_method("pricing_config_method"),
        pricing_period_balance("pricing_period_balance"),
        pricing_run("pricing_run"),
        pricing_run_error("pricing_run_error"),
        scan_event("scan_event"),
        serial_inventory("serial_inventory"),
        serial_transaction("serial_transaction"),
        site("site"),
        system_sequence("system_sequence"),
        transaction_type_mapping("transaction_type_mapping"),
        warehouse("warehouse"),
        warehouse_location("warehouse_location"),
        warehouse_metrics("warehouse_metrics"),
        warehouse_monthly_summary("warehouse_monthly_summary"),
        warehouse_stats("warehouse_stats"),
        warehouse_summary("warehouse_summary"),
        wms_outbound_amendment("wms_outbound_amendment"),
        wms_outbound_amendment_line("wms_outbound_amendment_line"),
        wms_outbound_variance("wms_outbound_variance"),
        wms_picking_execution("wms_picking_execution"),
        wms_picking_execution_code("wms_picking_execution_code"),
        wms_picking_issue_link("wms_picking_issue_link"),
        wms_request_fulfillment("wms_request_fulfillment"),
        wms_request_line("wms_request_line"),
        wms_task_line("wms_task_line"),
        wms_transfer_execution("wms_transfer_execution"),
        workflow_config("workflow_config"),
        item_exchange_history("item_exchange_history"),
        item_material("item_material");

        private final String value;

        EntityType(String value) {
            this.value = value;
        }

        /**
         * Physical table name; preserve legacy business values such as "lot".
         */
        public String getTableName() {
            return this == lot ? lot_master.value : value;
        }

        public static EntityType fromValue(String value) {
            for (EntityType entityType : EntityType.values()) {
                if (entityType.getValue().equalsIgnoreCase(value)) {
                    return entityType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Entity Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum ExportType {
        WORD(
                "WORD",
                List.of(".doc", ".docx"),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ),

        EXCEL(
                "EXCEL",
                List.of(".xlsx", ".xls"),
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        );

        private final String value;
        private final List<String> extensions;
        private final String contentType;

        ExportType(String value, List<String> extensions, String contentType) {
            this.value = value;
            this.extensions = extensions;
            this.contentType = contentType;
        }

        public static ExportType fromValue(String value) {
            for (ExportType t : values()) {
                if (t.value.equalsIgnoreCase(value)) {
                    return t;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Export Type cho giá trị: " + value);
        }

        public String defaultExtension() {
            return extensions.getFirst();
        }

        public static List<String> getExtensionsByValue(String value) {
            return Arrays.stream(values())
                    .filter(t -> t.value.equalsIgnoreCase(value))
                    .findFirst()
                    .map(ExportType::getExtensions)
                    .orElseThrow(() ->
                            new IllegalArgumentException("---> Unsupported export type: " + value)
                    );
        }
    }

    @Getter
    public enum TemplateType {
        GR("INV_GR"), // Nhap kho
        GI("INV_GI"), // Xuat kho
        ADJ("INV_ADJ"), // Dieu chinh
        TRANSFER("INV_TRN"); // Dieu chuyen; giu ma template tu Master Data

        private final String value;

        TemplateType(String value) {
            this.value = value;
        }

        public static TemplateType fromValue(String value) {
            for (TemplateType templateType : TemplateType.values()) {
                if (templateType.getValue().equalsIgnoreCase(value)) {
                    return templateType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Template Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum BusinessType {
        GR("GR"),
        GI("GI"),
        ADJ("ADJ"),
        TRANSFER("TRANSFER");

        private final String value;

        BusinessType(String value) {
            this.value = value;
        }

        public static BusinessType fromValue(String value) {
            for (BusinessType businessType : BusinessType.values()) {
                if (businessType.getValue().equalsIgnoreCase(value)) {
                    return businessType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Business Type cho giá trị: " + value);
        }
    }

    public enum WorkflowRootType {
        GR, GI, ADJ, TRANSFER, AUDIT;

        public static String resolveFromTransType(String transType, String transaction) {
            String transactionType = transaction;
            if (transactionType == null && transType != null) {
                transactionType = transType;
            }
            if (transactionType == null) {
                return null;
            }
            if (transactionType.equalsIgnoreCase("GR")) {
                return GR.name();
            }
            if (transactionType.equalsIgnoreCase("GI")) {
                return GI.name();
            }
            String normalizedTransactionType = transactionType.toUpperCase();
            if (normalizedTransactionType.equals("TRANSFER")
                    || normalizedTransactionType.startsWith("INV-TRN")
                    || normalizedTransactionType.startsWith("INV_TRN")) {
                return TRANSFER.name();
            }
            if (transactionType.equalsIgnoreCase("ADJ")
                    || transactionType.equalsIgnoreCase("ADJ-IN")
                    || transactionType.equalsIgnoreCase("ADJ-OUT")) {
                return ADJ.name();
            }
            return transactionType;
        }
    }

    @Getter
    public enum GenCodeType {
        ITEM("ITEM"),
        TRANSTYPE("TRANSTYPE"),
        TYPE("TYPE"),
        INV("INV");

        private final String value;

        GenCodeType(String value) {
            this.value = value;
        }

        public static GenCodeType fromValue(String value) {
            for (GenCodeType genCodeType : GenCodeType.values()) {
                if (genCodeType.getValue().equalsIgnoreCase(value)) {
                    return genCodeType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Gen Code Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum ScanEventType {
        ADD_ROW_ITEM("ADD_ROW_ITEM"),
        REMOVE_ROW_ITEM("REMOVE_ROW_ITEM");

        private final String value;

        ScanEventType(String value) {
            this.value = value;
        }

        public static ScanEventType fromValue(String value) {
            for (ScanEventType scanEventType : ScanEventType.values()) {
                if (scanEventType.getValue().equalsIgnoreCase(value)) {
                    return scanEventType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Scan Event Type cho giá trị: " + value);
        }
    }

    public enum DataType {
        STRING, NUMBER, DATE, BOOLEAN
    }

    @Getter
    public enum MODULE_ID {
        GL(1L),
        AR(2L),
        INV(3L),
        FA(4L),
        AP(5L),
        ALL(6L),
        PO(7L),
        POR(-7L),
        SO(8L),
        DOR(-8L);

        private final Long value;

        MODULE_ID(Long v) {
            this.value = v;
        }

        public Long v() {
            return this.value;
        }
    }

    public enum ManageType {
        QUANTITY("quantity"),
        PRICE("price");

        private final String key;

        ManageType(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    @Getter
    public enum AllocationType {
        SO("SO"),
        DO("DO"),
        GI("GI"),
        TRN("TRN"),
        TRANSFER("TRANSFER"),
        REQ_GI("REQ_GI"),
        REQ_TRANSFER("REQ_TRANSFER");

        private final String value;

        AllocationType(String value) {
            this.value = value;
        }

        public static AllocationType fromValue(String value) {
            for (AllocationType allocationType : AllocationType.values()) {
                if (allocationType.getValue().equalsIgnoreCase(value)) {
                    return allocationType;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Allocation Type cho giá trị: " + value);
        }
    }

    public enum AllocationState {
        HOLD, // Dang giu
        RELEASED, // Da huy giu
        CONFIRMED, // Da xac nhan giu
        CANCELLED, // Huy
        EXECUTED // Da thuc thi xuat kho
    }

    public enum RefUsageState {
        HOLD, // Dang giu han muc chung tu
        EXECUTED, // Da thuc thi xuat/nhap kho
        CANCELLED // Da huy thuc thi
    }

    @Getter
    public enum AllocationPolicy {
        AUTO("AUTO"), // Giu ngay
        NONE("NONE"), // Khong giu
        MANUAL("MANUAL"); // Giu sau

        private final String value;

        AllocationPolicy(String value) {
            this.value = value;
        }

        public static AllocationPolicy fromValue(String value) {
            for (AllocationPolicy allocationPolicy : AllocationPolicy.values()) {
                if (allocationPolicy.getValue().equalsIgnoreCase(value)) {
                    return allocationPolicy;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Allocation Policy cho giá trị: " + value);
        }
    }

    @Getter
    public enum TransactionPostingType {
        common(1),
        invert(2),
        negative(3),
        allocation(4);

        private final Integer value;

        TransactionPostingType(Integer v) {
            this.value = v;
        }

        public Integer v() {
            return this.value;
        }
    }

    @Getter
    public enum ItemAccountType {
        ACCOUNT("ACCOUNT"),   // accountId, Tai khoan ke toan
        REVENUE("REVENUE"),   // revenueAccount, tai khoan doanh thu
        COGS("COGS");      // cogsAccount, tai khoan gia von

        private final String value;

        ItemAccountType(String value) {
            this.value = value;
        }

        public static ItemAccountType fromValue(String value) {
            for (ItemAccountType type : ItemAccountType.values()) {
                if (type.getValue().equalsIgnoreCase(value)) {
                    return type;
                }
            }
            throw new IllegalArgumentException("Không tìm thấy Item Account Type cho giá trị: " + value);
        }
    }

    @Getter
    public enum WarehouseMonthlySummaryAction {
        REBUILD_MONTH("REBUILD_MONTH"),
        REBUILD_RANGE("REBUILD_RANGE"),
        CALCULATE_BALANCE("CALCULATE_BALANCE");

        private final String value;

        WarehouseMonthlySummaryAction(String value) {
            this.value = value;
        }

        public static WarehouseMonthlySummaryAction fromValue(String value) {
            if (value == null || value.isBlank()) {
                throw new BusinessException("Action is required");
            }

            for (WarehouseMonthlySummaryAction action : values()) {
                if (action.value.equalsIgnoreCase(value)) {
                    return action;
                }
            }

            throw new BusinessException("Invalid action: " + value);
        }
    }

    @Getter
    public enum JobSchedule {
        JOB_LOG_CLEANUP("job-log-cleanup"),
        WAREHOUSE_MONTHLY_SUMMARY("warehouse-monthly-summary"),
        PERIODIC_PRICING("periodic-pricing"),
        PARTITION_CREATE("partition-create");

        private final String value;

        JobSchedule(String value) {
            this.value = value;
        }

        public static JobSchedule fromValue(String value) {
            if (value == null || value.isBlank()) {
                throw new BusinessException("JobSchedule is required");
            }

            for (JobSchedule action : values()) {
                if (action.value.equalsIgnoreCase(value)) {
                    return action;
                }
            }

            throw new BusinessException("Invalid JobSchedule: " + value);
        }
    }

    @Getter
    public enum EventHandler {
        ERP_GL, GrHeader, DoHeader, PurchaseAllocation, InvoiceAdjustDiff
    }

    @Getter
    @AllArgsConstructor
    public enum PartitionTable {
        WAREHOUSE_MONTHLY_SUMMARY(
                "warehouse_monthly_summary",
                "month_date"
        );

        private final String table;

        private final String partitionColumn;
    }

    /**
     * Cấp đóng gói vật lý của hàng hóa trong WMS.
     */
    @Getter
    @AllArgsConstructor
    public enum PackagingType {
        EACH("Đơn vị lẻ nhỏ nhất của hàng hóa"),
        INNER("Bao gói trung gian nằm bên trong thùng lớn"),
        CASE("Thùng, hộp hoặc bao dùng để nhập và xuất hàng"),
        PALLET("Pallet dùng để gom nhiều thùng hoặc nhiều đơn vị hàng");
        private final String description;

        public static boolean isValid(String value) {
            return value != null && Arrays.stream(values()).anyMatch(v -> v.name().equalsIgnoreCase(value));
        }
    }

    /**
     * Nguồn hình thành barcode của quy cách đóng gói.
     */
    @Getter
    @AllArgsConstructor
    public enum PackagingBarcodeSource {
        MANUFACTURER("Barcode do nhà sản xuất in sẵn trên sản phẩm hoặc bao bì"),
        SUPPLIER("Barcode do nhà cung cấp cấp và gửi kèm hàng hóa"),
        INTERNAL("Barcode nội bộ do hệ thống doanh nghiệp tự sinh");
        private final String description;

        public static boolean isValid(String value) {
            return value != null && Arrays.stream(values()).anyMatch(v -> v.name().equalsIgnoreCase(value));
        }
    }

    /**
     * Chuẩn mã barcode được sử dụng để in hoặc quét.
     */
    @Getter
    @AllArgsConstructor
    public enum PackagingBarcodeType {
        EAN13("Barcode 13 chữ số thường dùng cho hàng bán lẻ"),
        UPC("Barcode sản phẩm phổ biến tại thị trường Bắc Mỹ"),
        GTIN14("Mã thương phẩm toàn cầu 14 chữ số cho cấp bao gói"),
        ITF14("Dạng barcode in trên thùng carton, biểu diễn GTIN-14"),
        CODE128("Barcode linh hoạt, phù hợp cho mã quản lý nội bộ"),
        QR("Mã hai chiều có thể chứa nhiều thông tin"),
        OTHER("Chuẩn barcode khác chưa được liệt kê");
        private final String description;

        public static boolean isValid(String value) {
            return value != null && Arrays.stream(values()).anyMatch(v -> v.name().equalsIgnoreCase(value));
        }
    }

    /**
     * Đơn vị dùng để khai báo dài, rộng và cao của quy cách.
     */
    @Getter
    @AllArgsConstructor
    public enum PackagingDimensionUom {
        MM("Milimét"), CM("Centimét"), M("Mét");
        private final String description;

        public static boolean isValid(String value) {
            return value != null && Arrays.stream(values()).anyMatch(v -> v.name().equalsIgnoreCase(value));
        }
    }

    /**
     * Đơn vị dùng để khai báo khối lượng tịnh và cả bì.
     */
    @Getter
    @AllArgsConstructor
    public enum PackagingWeightUom {
        G("Gam"), KG("Kilôgam"), T("Tấn"), LB("Pao");
        private final String description;

        public static boolean isValid(String value) {
            return value != null && Arrays.stream(values()).anyMatch(v -> v.name().equalsIgnoreCase(value));
        }
    }

    /**
     * Nguồn xác định quy cách trên một dòng giao dịch kho.
     */
    public enum PackagingSelectionSource {
        MANUAL,
        BARCODE,
        DEFAULT,
        AUTO_UNIQUE,
        NONE
    }

    @Getter
    public enum KeyMapper {
        id("id"), code("code"), states("states"), isInit("isInit"), isComplete("isComplete"), to("to"),
        subject("subject"), content("content"), title("title"),
        from("from"), cid("cid"), application("application"), refId("refId"), refType("refType"), web("web"),
        email("email"), status("status"), type("type"),
        startDate("startDate"),
        endDate("endDate"), parentCode("parentCode"), data("data"), name("name"), parentId("parentId"),
        description("description"), keyword("keyword"),
        rootId("rootId"), task("task"), log("log"), info("info"), projectCode("projectCode"), message("message"), totalEffort("totalEffort"), percentComplete("percentComplete"),
        startTime("startTime"), endTime("endTime"), effort("effort"), percent("percent"), parent("parent"), week("week");

        final String key;

        KeyMapper(String key) {
            this.key = key;
        }
    }

    @Getter
    public enum ValidationCode implements BusinessState {
        // Support dữ liệu mua hàng: giữ mã lỗi wire, quản lý tập trung cùng validation của Kho.
        support_purchase_movement_invalid_request("SUPPORT_PO_001", "support.purchase_movement.invalid_request", "support.purchase_movement.invalid_request"),
        support_purchase_movement_limit_exceeded("SUPPORT_PO_002", "support.purchase_movement.limit_exceeded", "support.purchase_movement.limit_exceeded"),

        gr_po_reference_invalid("15120", "gr_po.reference.invalid", "gr_po.reference.invalid"),
        gr_po_reference_scope("15121", "gr_po.reference.scope", "gr_po.reference.scope"),
        gr_po_reference_reserved("15122", "gr_po.reference.reserved", "gr_po.reference.reserved"),
        gr_po_cancel_dependency("15123", "gr_po.cancel.dependency", "gr_po.cancel.dependency"),

        // Common Data
        data_not_found("0001", "common.data.not_found", "common.data.not_found"),
        data_call_not_found("0002", "common.data.call.not_found", "common.data.call.not_found"),
        data_error_when_query("0003", "common.data.error.when_query", "common.data.error.when_query"),
        data_error_when_call_service("0004", "common.data.error.call_service", "common.data.error.call_service"),
        data_save_error("0005", "common.data.save.error", "common.data.save.error"),
        data_save_error_when_save("0006", "common.data.error.when_save", "common.data.error.when_save"),
        data_save_error_when_delete("0006", "common.data.error.when_delete", "common.data.error.when_delete"),
        data_refresh_table_view("0007", "common.data.error.refresh.table_view", "common.data.error.refresh.table_view"),
        data_approved("0008", "common.data.approved", "common.data.approved"),
        data_has_closed("0009", "common.data.has_closed", "common.data.has_closed"),
        data_has_closed_period("0010", "common.data.has_closed.period", "common.data.has_closed.period"),
        code_exists("4103", "code_exists", "code_exists"),
        // Field
        field_status("0012", "common.field.status", "common.field.status"),
        field_status_approved("0013", "common.field.status.approved", "common.field.status.approved"),
        field_status_pending("0014", "common.field.status.pending", "common.field.status.pending"),
        field_status_rejected("0015", "common.field.status.rejected", "common.field.status.rejected"),
        field_status_canceled("0016", "common.field.status.canceled", "common.field.status.canceled"),
        field_status_new("0017", "common.field.status.new", "common.field.status.new"),
        // Not Change
        not_change_application("1001", "common.validate.not_change.application", "common.validate.not_change.application"),
        not_change_module("1002", "common.validate.not_change.module", "common.validate.not_change.module"),
        not_change_code("1003", "common.validate.not_change.code", "common.validate.not_change.code"),
        not_change_type("1004", "common.validate.not_change.type", "common.validate.not_change.type"),
        not_change_category_type("1005", "common.validate.not_change.category_type", "common.validate.not_change.category_type"),
        not_change_record("1006", "common.validate.not_change.record", "common.validate.not_change.record"),
        not_change_task_type("1007", "common.validate.not_change.task_type", "common.validate.not_change.task_type"),
        not_change_data("1008", "common.validate.not_change.data", "common.validate.not_change.data"),
        not_change_status("1009", "common.validate.not_change.status", "common.validate.not_change.status"),
        not_change_transaction_type("1010", "common.validate.not_change.transaction_type", "common.validate.not_change.transaction_type"),
        not_change_document_code("1011", "common.validate.not_change.document_code", "common.validate.not_change.document_code"),
        // Not Bank
        not_blank_application("1101", "common.validate.not_blank.application", "common.validate.not_blank.application"),
        not_blank_module("1102", "common.validate.not_blank.module", "common.validate.not_blank.module"),
        not_blank_code("1103", "common.validate.not_blank.code", "common.validate.not_blank.code"),
        not_blank_name("1104", "common.validate.not_blank.name", "common.validate.not_blank.name"),
        not_blank_type("1105", "common.validate.not_blank.type", "common.validate.not_blank.type"),
        not_blank_source("1106", "common.validate.not_blank.source", "common.validate.not_blank.source"),
        not_blank_description("1107", "common.validate.not_blank.description", "common.validate.not_blank.description"),
        not_blank_category_type("1108", "common.validate.not_blank.category_type", "common.validate.not_blank.category_type"),
        not_blank_entity("1109", "common.validate.not_blank.entity", "common.validate.not_blank.entity"),
        not_blank_entity_type("1110", "common.validate.not_blank.entity_type", "common.validate.not_blank.entity_type"),
        not_blank_company_id("1111", "common.validate.not_blank.company_id", "common.validate.not_blank.company_id"),
        not_blank_org_id("1112", "common.validate.not_blank.org_id", "common.validate.not_blank.org_id"),
        not_blank_emp_id("1113", "common.validate.not_blank.emp_id", "common.validate.not_blank.emp_id"),
        not_blank_ref_id("1114", "common.validate.not_blank.ref_id", "common.validate.not_blank.ref_id"),
        not_blank_ref_type("1115", "common.validate.not_blank.ref_type", "common.validate.not_blank.ref_type"),
        not_blank_group_id("1116", "common.validate.not_blank.group_id", "common.validate.not_blank.group_id"),
        not_blank_request_id("1117", "common.validate.not_blank.request_id", "common.validate.not_blank.request_id"),
        not_blank_observer_id("1118", "common.validate.not_blank.observer_id", "common.validate.not_blank.observer_id"),
        not_blank_responsible_id("1119", "common.validate.not_blank.responsible_id", "common.validate.not_blank.responsible_id"),
        not_blank_date("1120", "common.validate.not_blank.date", "common.validate.not_blank.date"),
        not_blank_start_date("1121", "common.validate.not_blank.start_date", "common.validate.not_blank.start_date"),
        not_blank_end_date("1122", "common.validate.not_blank.end_date", "common.validate.not_blank.end_date"),
        not_blank_deadline("1123", "common.validate.not_blank.deadline", "common.validate.not_blank.deadline"),
        not_blank_unit("1124", "common.validate.not_blank.unit", "common.validate.not_blank.unit"),
        not_blank_pricing_method("1125", "common.validate.not_blank.pricing_method", "common.validate.not_blank.pricing_method"),
        // Not Found
        not_found_type("1201", "common.validate.not_found.type", "common.validate.not_found.type"),
        not_found_type_category("1202", "common.validate.not_found.type.category", "common.validate.not_found.type.category"),
        not_found_entity_type("1203", "common.validate.not_found.entity_type", "common.validate.not_found.entity_type"),
        not_found_ref_type("1204", "common.validate.not_found.ref_type", "common.validate.not_found.ref_type"),
        not_found_task_type("1205", "common.validate.not_found.task_type", "common.validate.not_found.task_type"),
        not_found_data("1206", "common.validate.not_found.data", "common.validate.not_found.data"),
        not_found_data_of("1206", "common.validate.not_found.data_of", "common.validate.not_found.data_of"),
        not_found_company("1207", "common.validate.not_found.company", "common.validate.not_found.company"),
        not_found_org("1208", "common.validate.not_found.org", "common.validate.not_found.org"),
        not_found_employee("1209", "common.validate.not_found.employee", "common.validate.not_found.employee"),
        not_found_status("1210", "common.validate.not_found.status", "common.validate.not_found.status"),
        not_found_state("1211", "common.validate.not_found.state", "common.validate.not_found.state"),
        not_found_application("1212", "common.validate.not_found.application", "common.validate.not_found.application"),
        not_found_config_generate_code("1213", "common.validate.not_found.config.generate_code", "common.validate.not_found.config.generate_code"),
        not_found_data_save("1214", "common.validate.not_found.data.save", "common.validate.not_found.data.save"),
        not_found_data_save_with("1215", "common.validate.not_found.data.save_with", "common.validate.not_found.data.save_with"),
        not_found_data_delete("1216", "common.validate.not_found.data.delete", "common.validate.not_found.data.delete"),
        not_found_data_parent("1217", "common.validate.not_found.data.parent", "common.validate.not_found.data.parent"),
        not_found_data_transaction_type("1218", "common.validate.not_found.data.transaction_type", "common.validate.not_found.data.transaction_type"),
        not_found_template("1219", "common.validate.not_found.template", "common.validate.not_found.template"),
        not_found_file("1220", "common.validate.not_found.file", "common.validate.not_found.file"),
        not_found_file_clone("1221", "common.validate.not_found.file_clone", "common.validate.not_found.file_clone"),
        not_found_file_fill("1222", "common.validate.not_found.file_fill", "common.validate.not_found.file_fill"),
        not_found_file_format("1223", "common.validate.not_found.file_format", "common.validate.not_found.file_format"),
        // Not Support
        not_support_status("1301", "common.validate.not_support.status", "common.validate.not_support.status"),
        not_support_state("1302", "common.validate.not_support.state", "common.validate.not_support.state"),
        not_support_state_alike("1303", "common.validate.not_support.state_alike", "common.validate.not_support.state_alike"),
        unsupported_pricing_method("1304", "common.validate.unsupported.pricing_method", "common.validate.unsupported.pricing_method"),
        unsupported_type("1305", "common.validate.unsupported.type.title", "common.validate.unsupported.type"),
        // Exists
        exists_code("1601", "common.validate.exists.code", "common.validate.exists.code"),
        exists_data("1602", "common.validate.exists.data", "common.validate.exists.data"),
        exists_data_detail("1602", "common.validate.exists.data_detail", "common.validate.exists.data_detail"),
        // Request
        request_invalid("1701", "common.validate.request.invalid", "common.validate.request.invalid"),
        request_required("1702", "common.validate.request.required", "common.validate.request.required"),
        request_in_workflow_or_finish("1703", "common.validate.request.workflow_or_finish", "common.validate.request.workflow_or_finish"),
        // Invalid
        invalid_data_type("1801", "common.validate.invalid.data_type", "common.validate.invalid.data_type"),
        invalid_code_utf_8("1802", "common.validate.invalid.code.utf_8", "common.validate.invalid.code.utf_8"),
        invalid_code_special("1803", "common.validate.invalid.code.special", "common.validate.invalid.code.special"),
        invalid_catalog_code("1806", "common.validate.invalid.catalog_code", "common.validate.invalid.catalog_code"),
        invalid_code_format("11460", "common.validate.invalid.code.format", "common.validate.invalid.code.format"),
        invalid_unit_format("1804", "common.validate.invalid.unit.format", "common.validate.invalid.unit.format"),
        invalid_pricing_method_format("1805", "common.validate.invalid.pricing_method.format", "common.validate.invalid.pricing_method.format"),
        // Workflow
        workflow_config_not_found("2101", "workflow_config.validate.not_found", "workflow_config.validate.not_found"),
        workflow_config_not_blank_code("2102", "workflow_config.validate.not_blank.code", "workflow_config.validate.not_blank.code"),
        workflow_config_not_blank_type("2103", "workflow_config.validate.not_blank.type", "workflow_config.validate.not_blank.type"),
        workflow_code_required("4093", "workflow_code_required", "workflow_code_required"),
        config_duplicate("4095", "config_duplicate", "config_duplicate"),
        not_found_config_workflow("4096", "not_found_config_workflow", "not_found_config_workflow"),

        // Transaction
        transaction_validate_adjust_increase("3001", "transaction.validate.adjust.increase", "transaction.validate.adjust.increase"),
        transaction_validate_adjust_decrease("3002", "transaction.validate.adjust.decrease", "transaction.validate.adjust.decrease"),
        total_amount_required("3003", "total_amount_required", "total_amount_required"),
        transaction_validate_not_found_quantity_exchange("3100", "transaction.validate.not_found.quantity.exchange", "transaction.validate.not_found.quantity.exchange"),
        transaction_validate_not_found_unit_cost_adjust("3101", "transaction.validate.not_found.unit_cost.adjust", "transaction.validate.not_found.unit_cost.adjust"),
        transaction_validate_not_found_unit("3102", "transaction.validate.not_found.unit", "transaction.validate.not_found.unit"),
        transaction_validate_not_found_warehouse("3103", "transaction.validate.not_found.warehouse", "transaction.validate.not_found.warehouse"),
        transaction_validate_not_blank_id("3200", "transaction.validate.not_blank.id", "transaction.validate.not_blank.id"),
        transaction_validate_not_blank_type("3201", "transaction.validate.not_blank.type", "transaction.validate.not_blank.type"),
        transaction_validate_not_blank_quantity("3202", "transaction.validate.not_blank.quantity", "transaction.validate.not_blank.quantity"),
        transaction_validate_not_blank_base_quantity("3203", "transaction.validate.not_blank.base_quantity", "transaction.validate.not_blank.base_quantity"),
        transaction_validate_not_blank_unit_cost("3204", "transaction.validate.not_blank.unit_cost", "transaction.validate.not_blank.unit_cost"),
        transaction_validate_not_blank_total_amount("3205", "transaction.validate.not_blank.total_amount", "transaction.validate.not_blank.total_amount"),
        transaction_validate_check_value_total_quantity_gi_lot_exceed("3300", "transaction.validate.check_value.total_quantity.gi_lot.exceed", "transaction.validate.check_value.total_quantity.gi_lot.exceed"),
        transaction_validate_check_value_lot_quantity_negative("3301", "transaction.validate.check_value.lot_quantity.negative", "transaction.validate.check_value.lot_quantity.negative"),
        transaction_validate_check_value_gr_quantity_exceed("3302", "transaction.validate.check_value.gr.quantity.exceed", "transaction.validate.check_value.gr.quantity.exceed"),
        transaction_validate_check_unit_gr_with_inv("3303", "transaction.validate.check_unit.gr.with.inv", "transaction.validate.check_unit.gr.with.inv"),
        transaction_validate_check_value_do_quantity_exceed("3303", "transaction.validate.check_value.do.quantity.exceed", "transaction.validate.check_value.do.quantity.exceed"),
        transaction_validate_check_adjust_unit_cost_bigger_origin("3304", "transaction.validate.check_adjust.unit_cost.bigger.origin", "transaction.validate.check_adjust.unit_cost.bigger.origin"),
        transaction_validate_check_adjust_unit_cost_smaller_origin("3305", "transaction.validate.check_adjust.unit_cost.smaller.origin", "transaction.validate.check_adjust.unit_cost.smaller.origin"),
        transaction_validate_check_duplicate_site_for_header("3306", "transaction.validate.check_duplicate.site_for_header", "transaction.validate.check_duplicate.site_for_header"),
        transaction_validate_quantity_not_positive("3307", "transaction.validate.quantity.not_positive", "transaction.validate.quantity.not_positive"),
        transaction_validate_total_amount_mismatch("3308", "transaction.validate.total_amount.mismatch", "transaction.validate.total_amount.mismatch"),
        transaction_validate_invalid_decimal("3309", "transaction.validate.invalid.decimal", "transaction.validate.invalid.decimal"),
        gi_material_validate_required_production_order("3310", "gi_material.validate.required.production_order", "gi_material.validate.required.production_order"),
        gi_material_validate_invalid_production_order("3311", "gi_material.validate.invalid.production_order", "gi_material.validate.invalid.production_order"),
        gi_material_validate_item_not_in_bom("3312", "gi_material.validate.item.not_in_bom", "gi_material.validate.item.not_in_bom"),
        gi_material_validate_exceed_available("3313", "gi_material.validate.exceed.available", "gi_material.validate.exceed.available"),
        gi_material_validate_production_site_required("3314", "gi_material.validate.production_site.required", "gi_material.validate.production_site.required"),
        gi_material_validate_production_site_mismatch("3315", "gi_material.validate.production_site.mismatch", "gi_material.validate.production_site.mismatch"),
        gr_prod_validate_required_production_order("3316", "gr_prod.validate.required.production_order", "gr_prod.validate.required.production_order"),
        gr_prod_validate_invalid_production_order("3317", "gr_prod.validate.invalid.production_order", "gr_prod.validate.invalid.production_order"),
        gr_prod_validate_item_mismatch("3318", "gr_prod.validate.item.mismatch", "gr_prod.validate.item.mismatch"),
        gr_prod_validate_exceed_available("3319", "gr_prod.validate.exceed.available", "gr_prod.validate.exceed.available"),
        gr_prod_validate_production_site_required("3320", "gr_prod.validate.production_site.required", "gr_prod.validate.production_site.required"),
        gr_prod_validate_production_site_mismatch("3321", "gr_prod.validate.production_site.mismatch", "gr_prod.validate.production_site.mismatch"),
        gr_prod_validate_unit_mismatch("3322", "gr_prod.validate.unit.mismatch", "gr_prod.validate.unit.mismatch"),

        // Production Inventory Reference
        prd_inv_ref_header_not_found("3323", "prd_inv_ref.validate.header.not_found", "prd_inv_ref.validate.header.not_found"),
        prd_inv_ref_original_not_found("3324", "prd_inv_ref.validate.original.not_found", "prd_inv_ref.validate.original.not_found"),
        transaction_validate_sync_base_unit_mismatch("3314", "transaction.validate.sync.base_unit.mismatch", "transaction.validate.sync.base_unit.mismatch"),
        transaction_validate_sync_base_quantity_mismatch("3315", "transaction.validate.sync.base_quantity.mismatch", "transaction.validate.sync.base_quantity.mismatch"),

        // Lot Transaction
        lot_transaction_not_blank_item_code("4000", "lot_transaction.validate.not_blank.item_code", "lot_transaction.validate.not_blank.item_code"),
        lot_transaction_not_blank_site_code("4001", "lot_transaction.validate.not_blank.site_code", "lot_transaction.validate.not_blank.site_code"),
        lot_transaction_not_blank_warehouse_code("4002", "lot_transaction.validate.not_blank.warehouse_code", "lot_transaction.validate.not_blank.warehouse_code"),
        lot_transaction_validate_not_found_lot("4100", "lot_transaction.validate.not_found.lot", "lot_transaction.validate.not_found.lot"),
        lot_transaction_validate_not_found_lot_source("4101", "lot_transaction.validate.not_found.lot_source", "lot_transaction.validate.not_found.lot_source"),
        lot_transaction_validate_not_found_lot_target("4102", "lot_transaction.validate.not_found.lot_target", "lot_transaction.validate.not_found.lot_target"),
        lot_transaction_validate_insufficient_availability("4200", "lot_transaction.validate.insufficient_availability", "lot_transaction.validate.insufficient_availability"),
        lot_transaction_validate_insufficient_availability_detail("4201", "lot_transaction.validate.insufficient_availability_detail", "lot_transaction.validate.insufficient_availability_detail"),
        lot_transaction_validate_transfer_availability_conflicts("4299", "lot_transaction.validate.transfer_availability_title", "lot_transaction.validate.transfer_availability_conflicts"),
        lot_transaction_validate_invalid_transfer_pair("4202", "lot_transaction.validate.invalid_transfer_pair", "lot_transaction.validate.invalid_transfer_pair"),
        lot_transaction_validate_duplicate_transfer_ref_code("4203", "lot_transaction.validate.duplicate_transfer_ref_code", "lot_transaction.validate.duplicate_transfer_ref_code"),
        lot_transaction_validate_not_equals_transfer_quantity("4204", "lot_transaction.validate.not_equals_transfer_quantity", "lot_transaction.validate.not_equals_transfer_quantity"),
        lot_transaction_validate_not_found_inv_transaction("4205", "lot_transaction.validate.not_found.inv_transaction", "lot_transaction.validate.not_found.inv_transaction"),
        lot_transaction_validate_not_found_transfer_pair("4206", "lot_transaction.validate.not_found.transfer_pair", "lot_transaction.validate.not_found.transfer_pair"),
        lot_transaction_validate_quantity_invalid("4207", "lot_transaction.validate.quantity.invalid", "lot_transaction.validate.quantity.invalid"),

        // Item Warehouse
        item_warehouse_validate_not_found("5001", "item_warehouse.validate.not_found", "item_warehouse.validate.not_found"),
        item_warehouse_validate_not_found_detail("5001", "item_warehouse.validate.not_found_detail", "item_warehouse.validate.not_found_detail"),
        item_warehouse_validate_not_enough("5002", "item_warehouse.validate.not_enough", "item_warehouse.validate.not_enough"),
        item_warehouse_validate_not_enough_detail("5002", "item_warehouse.validate.not_enough_detail", "item_warehouse.validate.not_enough_detail"),
        gi_import_stock_not_found("5001", "gi.import.stock.not_found", "gi.import.stock.not_found"),
        gi_import_stock_insufficient("5002", "gi.import.stock.insufficient", "gi.import.stock.insufficient"),

        // SO reservation - source scope, configuration and stock
        so_reservation_site_inactive("8694", "so_reservation.site_inactive", "so_reservation.site_inactive"),
        so_reservation_scope_invalid("8684", "so_reservation.scope_invalid", "so_reservation.scope_invalid"),
        so_reservation_line_invalid("8687", "so_reservation.line_invalid", "so_reservation.line_invalid"),
        so_reservation_duplicate("8688", "so_reservation.duplicate", "so_reservation.duplicate"),
        so_reservation_stock_missing("8689", "so_reservation.stock_missing", "so_reservation.stock_missing"),
        so_reservation_stock_insufficient("8690", "so_reservation.stock_insufficient", "so_reservation.stock_insufficient"),
        so_reservation_balance_invalid("8691", "so_reservation.balance_invalid", "so_reservation.balance_invalid"),
        so_reservation_unit_invalid("8692", "so_reservation.unit_invalid", "so_reservation.unit_invalid"),

        // Item Warehouse Allocation
        item_warehouse_allocation_validate_not_found("5001", "item_warehouse_allocation.validate.not_found", "item_warehouse_allocation.validate.not_found"),
        item_warehouse_allocation_validate_not_enough("5002", "item_warehouse_allocation.validate.not_enough", "item_warehouse_allocation.validate.not_enough"),
        item_warehouse_allocation_validate_not_enough_detail("5002", "item_warehouse_allocation.validate.not_enough_detail", "item_warehouse_allocation.validate.not_enough_detail"),
        item_warehouse_allocation_validate_invalid_parent("11426", "item_warehouse_allocation.validate.invalid_parent.ref_id", "item_warehouse_allocation.validate.invalid_parent.ref_id"),

        // Item Site
        item_site_validate_not_found("5001", "item_site.validate.not_found", "item_site.validate.not_found"),
        item_site_validate_not_enough_quantity("5002", "item_site.validate.not_enough.quantity", "item_site.validate.not_enough.quantity"),
        item_site_validate_not_enough_cost("5003", "item_site.validate.not_enough.cost", "item_site.validate.not_enough.cost"),
        item_site_config_required("5004", "item_site.config.required", "item_site.config.required"),
        item_site_config_changed("5005", "item_site.config.changed", "item_site.config.changed"),
        item_site_stock_insufficient("5006", "item_site.stock.insufficient", "item_site.stock.insufficient"),
        item_site_stock_source_invalid("5007", "item_site.stock.source_invalid", "item_site.stock.source_invalid"),

        // Item
        // Item - Ma loi cu
        item_code_exists("4040", "item_code_exists", "item_code_exists"),
        item_code_required("4041", "item_code_required", "item_code_required"),
        item_name_required("4042", "item_name_required", "item_name_required"),
        item_category_required("4043", "item_category_required", "item_category_required"),
        item_unit_required("4044", "item_unit_required", "item_unit_required"),
        item_code_invalid("4045", "item_code_invalid", "item_code_invalid"),
        item_not_found_or_inactive("4046", "item_not_found_or_inactive", "item_not_found_or_inactive"),

        // Item - Ma va truong bat buoc
        item_validate_exists_code("6100", "item.validate.exists.code", "item.validate.exists.code"),
        item_validate_required_code("6201", "item.validate.required.code", "item.validate.required.code"),
        item_validate_required_name("6202", "item.validate.required.name", "item.validate.required.name"),
        item_validate_required_type("6203", "item.validate.required.type", "item.validate.required.type"),
        item_validate_required_group("6204", "item.validate.required.group", "item.validate.required.group"),
        item_validate_required_origin("6205", "item.validate.required.origin", "item.validate.required.origin"),
        item_validate_required_property("6206", "item.validate.required.property", "item.validate.required.property"),
        item_validate_required_unit("6207", "item.validate.required.unit", "item.validate.required.unit"),
        item_validate_required_pricing_method("6208", "item.validate.required.pricing_method", "item.validate.required.pricing_method"),
        item_validate_required_min_on_hand("6209", "item.validate.required.min_on_hand", "item.validate.required.min_on_hand"),
        item_validate_required_max_on_hand("6210", "item.validate.required.max_on_hand", "item.validate.required.max_on_hand"),
        item_validate_required_standard_cost("6211", "item.validate.required.standard_cost", "item.validate.required.standard_cost"),
        item_validate_required_account_id("6212", "item.validate.required.account_id", "item.validate.required.account_id"),
        item_validate_required_shelf_life("6213", "item.validate.required.shelf_life", "item.validate.required.shelf_life"),
        item_validate_required_attribute("6214", "item.validate.required.attribute", "item.validate.required.attribute"),

        // Item - Du lieu khong ton tai
        item_validate_not_found("6300", "item.validate.not_found", "item.validate.not_found"),
        item_validate_not_found_detail("6300", "item.validate.not_found_detail", "item.validate.not_found_detail"),
        item_validate_not_found_group("6301", "item.validate.not_found.group", "item.validate.not_found.group"),
        item_validate_not_found_type("6302", "item.validate.not_found.type", "item.validate.not_found.type"),
        item_validate_not_found_origin("6303", "item.validate.not_found.origin", "item.validate.not_found.origin"),
        item_validate_not_found_property("6304", "item.validate.not_found.property", "item.validate.not_found.property"),
        item_validate_not_found_unit_base("6305", "item.validate.not_found.unit_base", "item.validate.not_found.unit_base"),
        item_validate_not_found_pricing_method("6306", "item.validate.not_found.pricing_method", "item.validate.not_found.pricing_method"),
        item_validate_not_found_unit("6307", "item.validate.not_found.unit", "item.validate.not_found.unit"),
        item_validate_not_found_attribute("6308", "item.validate.not_found.attribute", "item.validate.not_found.attribute"),
        item_validate_not_found_id("11200", "item.validate.not_found.id", "item.validate.not_found.id"),

        // Item - Trang thai, loai va ngung su dung
        item_validate_inactive("6403", "item.validate.inactive", "item.validate.inactive"),
        item_validate_non_inventory_type("6413", "item.validate.non_inventory_type", "item.validate.non_inventory_type"),
        item_validate_inactive_stock("6404", "item.validate.inactive.stock", "item.validate.inactive.stock"),
        item_validate_inactive_inventory_usage("6416", "item.validate.inactive.inventory_usage", "item.validate.inactive.inventory_usage"),
        item_validate_inactive_po_usage("6417", "item.validate.inactive.po_usage", "item.validate.inactive.po_usage"),

        // Item - Doi ma, don vi va phuong phap tinh gia
        item_validate_not_change_code("6400", "item.validate.not_change.code", "item.validate.not_change.code"),
        item_validate_not_change_unit("6401", "item.validate.not_change.unit", "item.validate.not_change.unit"),
        item_unit_inventory_usage("6405", "item.validate.unit.inventory_usage", "item.validate.unit.inventory_usage"),
        item_unit_storage_usage("6406", "item.validate.unit.storage_usage", "item.validate.unit.storage_usage"),
        item_unit_po_usage("6409", "item.validate.unit.po_usage", "item.validate.unit.po_usage"),
        item_unit_usage_batch_limit("6407", "item.validate.unit.usage_batch_limit", "item.validate.unit.usage_batch_limit"),
        item_unit_usage_check_failed("6410", "item.validate.unit.usage_check_failed", "item.validate.unit.usage_check_failed"),
        item_validate_not_change_pricing_method("6402", "item.validate.not_change.pricing_method", "item.validate.not_change.pricing_method"),
        item_pricing_inventory_usage("6408", "item.validate.pricing_method.inventory_usage", "item.validate.pricing_method.inventory_usage"),

        // Item - Rang buoc cau hinh
        item_validate_equals_min_max_on_hand("6500", "item.validate.equals.min_max_on_hand", "item.validate.equals.min_max_on_hand"),
        item_validate_check_with_pricing_method_lot("6501", "item.validate.check_with.pricing_method.lot", "item.validate.check_with.pricing_method.lot"),
        item_validate_check_with_stock("6502", "item.validate.check_with.stock", "item.validate.check_with.stock"),
        item_validate_serial_supplier_requires_serial("6506", "item.validate.serial_supplier_requires_serial", "item.validate.serial_supplier_requires_serial"),

        // Item - Kiem tra su dung va cap nhat
        item_mutation_blocked("6411", "item.validate.mutation.blocked", "item.validate.mutation.blocked"),
        item_validate_usage_request_invalid("6414", "item.validate.usage.request.invalid", "item.validate.usage.request.invalid"),
        item_validate_usage_query_failed("6415", "item.validate.usage.query.failed", "item.validate.usage.query.failed"),

        // Item - Khoa cap nhat
        item_validate_lock_timeout("6503", "item.validate.lock.timeout", "item.validate.lock.timeout"),
        item_validate_lock_interrupted("6504", "item.validate.lock.interrupted", "item.validate.lock.interrupted"),
        item_validate_lock_key_required("6505", "item.validate.lock_key.required", "item.validate.lock_key.required"),

        // Quy doi don vi hang hoa - Du lieu dau vao
        item_exchange_request_required("6507", "item_exchange.validate.request.required", "item_exchange.validate.request.required"),
        item_exchange_rate_positive("6508", "item_exchange.validate.rate.positive", "item_exchange.validate.rate.positive"),
        item_exchange_identity_rate_invalid("6509", "item_exchange.validate.identity_rate.invalid", "item_exchange.validate.identity_rate.invalid"),
        item_exchange_whole_quantity_conflict("6510", "item_exchange.validate.whole_quantity.conflict", "item_exchange.validate.whole_quantity.conflict"),
        // Quy doi don vi hang hoa - Quy doi goc
        item_exchange_locked_immutable("6511", "item_exchange.validate.locked.immutable", "item_exchange.validate.locked.immutable"),
        item_exchange_locked_disable("6512", "item_exchange.validate.locked.disable", "item_exchange.validate.locked.disable"),
        item_exchange_multiple_base("6515", "item_exchange.validate.multiple_base", "item_exchange.validate.multiple_base"),
        item_exchange_base_rate_invalid("6516", "item_exchange.validate.base_rate.invalid", "item_exchange.validate.base_rate.invalid"),
        // Quy doi don vi hang hoa - Trung lap du lieu
        item_exchange_duplicate("6513", "item_exchange.validate.duplicate", "item_exchange.validate.duplicate"),
        item_exchange_persisted_duplicate("6514", "item_exchange.validate.persisted_duplicate", "item_exchange.validate.persisted_duplicate"),
        // Quy doi don vi hang hoa - Do thi quy doi
        item_exchange_item_config_missing("6517", "item_exchange.validate.item_config.missing", "item_exchange.validate.item_config.missing"),
        item_exchange_base_unit_missing("6518", "item_exchange.validate.base_unit.missing", "item_exchange.validate.base_unit.missing"),
        item_exchange_path_ambiguous("6519", "item_exchange.validate.path.ambiguous", "item_exchange.validate.path.ambiguous"),
        item_exchange_base_path_missing("6528", "item_exchange.validate.base_path.title", "item_exchange.validate.base_path.missing"),
        // Quy doi don vi hang hoa - Cap nhat cau hinh
        item_exchange_base_change_config_required("6412", "item_exchange.validate.base_change.config_required", "item_exchange.validate.base_change.config_required"),
        item_exchange_item_immutable("6520", "item_exchange.validate.item.immutable", "item_exchange.validate.item.immutable"),
        // Quy doi don vi hang hoa - So luong va ket qua
        item_exchange_whole_quantity_required("6522", "item_exchange.validate.whole_quantity.required", "item_exchange.validate.whole_quantity.required"),
        item_exchange_result_non_terminating("6523", "item_exchange.validate.result.non_terminating", "item_exchange.validate.result.non_terminating"),
        item_exchange_precision_exceeded("6524", "item_exchange.validate.precision.exceeded", "item_exchange.validate.precision.exceeded"),
        item_exchange_serial_decimal_invalid("6527", "item_exchange.validate.serial_decimal.invalid", "item_exchange.validate.serial_decimal.invalid"),
        // Quy doi don vi hang hoa - Phan trang lich su
        item_exchange_paging_invalid("6525", "item_exchange.validate.paging.invalid", "item_exchange.validate.paging.invalid"),
        item_exchange_sort_invalid("6526", "item_exchange.validate.sort.invalid", "item_exchange.validate.sort.invalid"),

        // Item Material
        item_material_id_required("4200", "item_material.validate.material_item_id_required", "item_material.validate.material_item_id_required"),
        item_material_self_reference("4201", "item_material.validate.self_reference", "item_material.validate.self_reference"),
        item_material_quantity_positive("4202", "item_material.validate.quantity_positive", "item_material.validate.quantity_positive"),
        item_material_ratio_range("4203", "item_material.validate.ratio_range", "item_material.validate.ratio_range"),
        item_material_not_found_or_inactive("4204", "item_material.validate.material_not_found_or_inactive", "item_material.validate.material_not_found_or_inactive"),

        // Lot Master
        lot_master_validate_required_data("7000", "lot_master.validate.required.data", "lot_master.validate.required.data"),
        lot_master_validate_required_data_lot("7001", "lot_master.validate.required.data.lot", "lot_master.validate.required.data.lot"),
        lot_master_validate_required_data_transfer("7002", "lot_master.validate.required.data.transfer", "lot_master.validate.required.data.transfer"),
        lot_master_validate_required_data_split("7003", "lot_master.validate.required.data.split", "lot_master.validate.required.data.split"),
        lot_master_validate_required_minimum_merge("7004", "lot_master.validate.required.minimum_merge", "lot_master.validate.required.minimum_merge"),
        lot_master_validate_not_found("7102", "lot_master.validate.not_found", "lot_master.validate.not_found"),
        lot_master_validate_not_found_header_id("7103", "lot_master.validate.not_found.header_id", "lot_master.validate.not_found.header_id"),
        lot_master_validate_not_enough_quantity("7200", "lot_master.validate.not_enough.quantity", "lot_master.validate.not_enough.quantity"),
        lot_master_validate_not_enough_quantity_split("7201", "lot_master.validate.not_enough.quantity.split", "lot_master.validate.not_enough.quantity.split"),
        lot_master_validate_not_enough_quantity_transfer("7201", "lot_master.validate.not_enough.quantity.transfer", "lot_master.validate.not_enough.quantity.transfer"),
        lot_master_validate_not_same_merge_item("7300", "lot_master.validate.not_same.merge.item", "lot_master.validate.not_same.merge.item"),
        lot_master_validate_not_same_merge_site("7301", "lot_master.validate.not_same.merge.site", "lot_master.validate.not_same.merge.site"),
        lot_master_validate_not_same_merge_warehouse("7302", "lot_master.validate.not_same.merge.warehouse", "lot_master.validate.not_same.merge.warehouse"),
        lot_master_validate_not_same_merge_status("7303", "lot_master.validate.not_same.merge.status", "lot_master.validate.not_same.merge.status"),
        lot_master_validate_transfer_location_mismatch("7304", "lot_master.validate.transfer_location_mismatch", "lot_master.validate.transfer_location_mismatch"),
        lot_master_validate_transfer_same_storage("7305", "lot_master.validate.transfer_same_storage", "lot_master.validate.transfer_same_storage"),
        lot_master_validate_reference_mismatch("7306", "lot_master.validate.reference_mismatch", "lot_master.validate.reference_mismatch"),
        lot_master_validate_source_mismatch("7307", "lot_master.validate.source_mismatch", "lot_master.validate.source_mismatch"),
        lot_master_validate_not_transfer_quantity_all("7400", "lot_master.validate.not_transfer.quantity.all", "lot_master.validate.not_transfer.quantity.all"),
        lot_master_validate_not_split_quantity_all("7500", "lot_master.validate.not_split.quantity.all", "lot_master.validate.not_split.quantity.all"),
        // Hạn sử dụng lô: cấu hình, snapshot nhập kho và ngày thực tế.
        lot_master_expiry_policy_invalid("7600", "lot_master.validate.expiry.policy.invalid",
                "lot_master.validate.expiry.policy.invalid"),
        lot_master_expiry_policy_stale("7601", "lot_master.validate.expiry.policy.stale",
                "lot_master.validate.expiry.policy.stale"),
        lot_master_expiry_required("7602", "lot_master.validate.expiry.required",
                "lot_master.validate.expiry.required"),
        lot_master_expiry_manufacture_required("7603", "lot_master.validate.expiry.manufacture.required",
                "lot_master.validate.expiry.manufacture.required"),
        lot_master_expiry_dates_invalid("7604", "lot_master.validate.expiry.dates.invalid",
                "lot_master.validate.expiry.dates.invalid"),
        lot_master_expiry_expired("7605", "lot_master.validate.expiry.expired", "lot_master.validate.expiry.expired"),
        lot_master_expiry_dates_mismatch("7606", "lot_master.validate.expiry.dates.mismatch",
                "lot_master.validate.expiry.dates.mismatch"),
        lot_master_expiry_snapshot_missing("7607", "lot_master.validate.expiry.snapshot.missing",
                "lot_master.validate.expiry.snapshot.missing"),
        lot_master_expiry_snapshot_invalid("7608", "lot_master.validate.expiry.snapshot.invalid",
                "lot_master.validate.expiry.snapshot.invalid"),
        lot_master_expiry_migration_busy("7609", "lot_master.validate.expiry.migration.busy",
                "lot_master.validate.expiry.migration.busy"),
        lot_master_expiry_migration_write_changed("7610", "lot_master.validate.expiry.migration.write.changed",
                "lot_master.validate.expiry.migration.write.changed"),
        lot_master_expiry_migration_schema_changed("7611", "lot_master.validate.expiry.migration.schema.changed",
                "lot_master.validate.expiry.migration.schema.changed"),

        // Vong doi lo
        lot_master_protected_date_immutable("14510", "lot_master.validate.protected_date.immutable", "lot_master.validate.protected_date.immutable"),
        lot_master_expired_not_allowed("14511", "lot_master.validate.expired.not_allowed", "lot_master.validate.expired.not_allowed"),

        // Chinh sach lo thu cong
        lot_policy_manual_catalog_required("14501", "lot_policy.validate.manual.catalog.required", "lot_policy.validate.manual.catalog.required"),
        lot_policy_catalog_not_eligible("14502", "lot_policy.validate.catalog.not_eligible", "lot_policy.validate.catalog.not_eligible"),
        lot_binding_save_failed("14512", "lot_binding.save.failed", "lot_binding.save.failed"),
        lot_binding_concurrent_update("14513", "lot_binding.validate.concurrent_update", "lot_binding.validate.concurrent_update"),
        lot_binding_company_mismatch("14514", "lot_binding.validate.company_mismatch", "lot_binding.validate.company_mismatch"),

        // Danh muc lo thu cong
        lot_catalog_invalid_period("14503", "lot_catalog.validate.period.invalid", "lot_catalog.validate.period.invalid"),
        lot_catalog_duplicate_code("14504", "lot_catalog.validate.code.duplicate", "lot_catalog.validate.code.duplicate"),
        lot_catalog_invalid_state_transition("14505", "lot_catalog.validate.state_transition.invalid", "lot_catalog.validate.state_transition.invalid"),
        lot_catalog_used_identity_immutable("14506", "lot_catalog.validate.used_identity.immutable", "lot_catalog.validate.used_identity.immutable"),
        lot_catalog_invalid_status_filter("14507", "lot_catalog.validate.status_filter.invalid", "lot_catalog.validate.status_filter.invalid"),
        lot_catalog_expiry_amendment_requires_used_lot("14508", "lot_catalog.validate.expiry_amendment.used_lot.required", "lot_catalog.validate.expiry_amendment.used_lot.required"),
        lot_catalog_invalid_expiry_amendment("14509", "lot_catalog.validate.expiry_amendment.invalid", "lot_catalog.validate.expiry_amendment.invalid"),

        // Inv Header
        inv_header_code_exists("4050", "inv_header_code_exists", "inv_header_code_exists"),
        inv_header_code_required("4051", "inv_header_code_required", "inv_header_code_required"),
        inv_header_trans_date_required("4052", "inv_header_trans_date_required", "inv_header_trans_date_required"),
        inv_header_from_site_required("4053", "inv_header_from_site_required", "inv_header_from_site_required"),
        inv_header_to_site_required("4054", "inv_header_to_site_required", "inv_header_to_site_required"),
        inv_header_warehouse_site_mismatch("4055", "inv_header_warehouse_site_mismatch", "inv_header_warehouse_site_mismatch"),
        inv_header_same_warehouse("4056", "inv_header_same_warehouse", "inv_header_same_warehouse"),
        inv_header_site_required("4057", "inv_header_site_required", "inv_header_site_required"),
        inv_header_warehouse_required("4058", "inv_header_warehouse_required", "inv_header_warehouse_required"),
        inv_header_from_warehouse_site_required("4059", "inv_header_from_warehouse_site_required", "inv_header_from_warehouse_site_required"),
        inv_header_to_warehouse_site_required("4060", "inv_header_to_warehouse_site_required", "inv_header_to_warehouse_site_required"),
        inv_header_currency_required("4067", "inv_header_currency_required", "inv_header_currency_required"),
        header_approve_not_create_lot("4095", "header_approve_not_create_lot", "header_approve_not_create_lot"),
        inv_header_not_init("4097", "inv_header_not_init", "inv_header_not_init"),
        inv_header_not_pending("4099", "inv_header_not_pending", "inv_header_not_pending"),
        inv_header_trans_type_required("4100", "inv_header_trans_type_required", "inv_header_trans_type_required"),
        period_required("4101", "period_required", "period_required"),
        inv_header_validate_required_transaction("8001", "inv_header.validate.required.transaction", "inv_header.validate.required.transaction"),
        inv_header_validate_required_lot_transaction("8002", "inv_header.validate.required.lot_transaction", "inv_header.validate.required.lot_transaction"),
        inv_header_validate_required_trans_code("8003", "inv_header.validate.required.trans_code", "inv_header.validate.required.trans_code"),
        inv_header_validate_required_trans_date("8004", "inv_header.validate.required.trans_date", "inv_header.validate.required.trans_date"),
        inv_header_validate_required_document_date("8005", "inv_header.validate.required.document_date", "inv_header.validate.required.document_date"),
        inv_header_validate_required_period("8006", "inv_header.validate.required.period", "inv_header.validate.required.period"),
        inv_header_validate_required_currency("8007", "inv_header.validate.required.currency", "inv_header.validate.required.currency"),
        inv_header_validate_required_ref_code("8008", "inv_header.validate.required.ref_code", "inv_header.validate.required.ref_code"),
        inv_header_validate_required_ref_header_code("8009", "inv_header.validate.required.ref_header_code", "inv_header.validate.required.ref_header_code"),
        inv_header_validate_required_item_code("8010", "inv_header.validate.required.item_code", "inv_header.validate.required.item_code"),
        inv_header_validate_required_site_code("8011", "inv_header.validate.required.site_code", "inv_header.validate.required.site_code"),
        inv_header_validate_required_warehouse_code("8012", "inv_header.validate.required.warehouse_code", "inv_header.validate.required.warehouse_code"),
        inv_header_validate_required_inv_header_id("8013", "inv_header.validate.required.inv_header_id", "inv_header.validate.required.inv_header_id"),
        inv_header_validate_required_related_ref("8014", "inv_header.validate.required.related_ref", "inv_header.validate.required.related_ref"),
        inv_header_validate_required_sync_auto("8015", "inv_header.validate.required.sync_auto", "inv_header.validate.required.sync_auto"),
        inv_header_validate_not_found("8100", "inv_header.validate.not_found", "inv_header.validate.not_found"),
        inv_header_validate_not_found_transaction("8101", "inv_header.validate.not_found.transaction", "inv_header.validate.not_found.transaction"),
        inv_header_validate_not_found_transaction_type("8102", "inv_header.validate.not_found.transaction_type", "inv_header.validate.not_found.transaction_type"),
        inv_header_validate_not_found_trans_code("8103", "inv_header.validate.not_found.trans_code", "inv_header.validate.not_found.trans_code"),
        inv_header_validate_not_found_site("8104", "inv_header.validate.not_found.site", "inv_header.validate.not_found.site"),
        inv_header_validate_not_found_site_detail("8104", "inv_header.validate.not_found.site_detail", "inv_header.validate.not_found.site_detail"),
        inv_header_validate_not_found_period("8105", "inv_header.validate.not_found.period", "inv_header.validate.not_found.period"),
        inv_header_validate_not_found_check_period("8106", "inv_header.validate.not_found.check_period", "inv_header.validate.not_found.check_period"),
        inv_header_validate_not_change_code("8201", "inv_header.validate.not_change.code", "inv_header.validate.not_change.code"),
        inv_header_validate_not_change_trans_code("8202", "inv_header.validate.not_change.trans_code", "inv_header.validate.not_change.trans_code"),
        inv_header_validate_not_change_site("8203", "inv_header.validate.not_change.site", "inv_header.validate.not_change.site"),
        inv_header_validate_not_change_to_site("8204", "inv_header.validate.not_change.to_site", "inv_header.validate.not_change.to_site"),
        inv_header_validate_not_change_site_with_trans_type("8205", "inv_header.validate.not_change.site.with.trans_type", "inv_header.validate.not_change.site.with.trans_type"),
        inv_header_validate_not_change_site_with_cancel_document("8206", "inv_header.validate.not_change.site.with.cancel_document", "inv_header.validate.not_change.site.with.cancel_document"),
        inv_header_validate_not_equals_transaction("8300", "inv_header.validate.not_equals.transaction", "inv_header.validate.not_equals.transaction"),
        inv_header_validate_legacy_transfer_not_supported("8301", "inv_header.validate.legacy_transfer_not_supported", "inv_header.validate.legacy_transfer_not_supported"),
        inv_header_validate_not_action_transaction_cancel_document("8400", "inv_header.validate.not_action.transaction.cancel_document", "inv_header.validate.not_action.transaction.cancel_document"),
        inv_header_validate_not_action_transaction_only_warehouse("8401", "inv_header.validate.not_action.transaction.only_warehouse", "inv_header.validate.not_action.transaction.only_warehouse"),
        inv_header_validate_not_action_transaction_canceled("8402", "inv_header.validate.not_action.transaction.canceled", "inv_header.validate.not_action.transaction.canceled"),
        inv_header_validate_cancel_document_downstream_inventory_movement("8403", "inv_header.validate.cancel_document.downstream_inventory_movement", "inv_header.validate.cancel_document.downstream_inventory_movement"),
        inv_header_historical_stock_insufficient("8420", "inv_header.stock_history.insufficient",
                "inv_header.stock_history.insufficient"),
        inv_header_historical_stock_negative_balance("8420", "inv_header.stock_history.negative_balance",
                "inv_header.stock_history.negative_balance"),
        inv_header_historical_stock_lot_required("8421", "inv_header.stock_history.lot_required",
                "inv_header.stock_history.lot_required"),
        inv_header_historical_stock_source_invalid("8422", "inv_header.stock_history.source_invalid",
                "inv_header.stock_history.source_invalid"),
        inv_header_duplicate_item_storage("8423", "inv_header.validate.duplicate_item_storage",
                "inv_header.validate.duplicate_item_storage"),
        inv_header_backdated_replay_retry_invalid("8424", "inv_header.backdated_replay.retry_invalid",
                "inv_header.backdated_replay.retry_invalid"),
        inv_header_cancel_negative_warehouse("8404", "inv_header.cancel.negative_warehouse",
                "inv_header.cancel.negative_warehouse"),
        inv_header_cancel_reserved_warehouse("8405", "inv_header.cancel.reserved_warehouse",
                "inv_header.cancel.reserved_warehouse"),
        inv_header_cancel_negative_lot("8406", "inv_header.cancel.negative_lot",
                "inv_header.cancel.negative_lot"),
        inv_header_cancel_negative_lot_value("8407", "inv_header.cancel.negative_lot_value",
                "inv_header.cancel.negative_lot_value"),
        inv_header_cancel_receipt_quantity_mismatch("8408", "inv_header.cancel.receipt_quantity_mismatch",
                "inv_header.cancel.receipt_quantity_mismatch"),
        inv_header_cancel_missing_standard_cost("8409", "inv_header.cancel.missing_standard_cost",
                "inv_header.cancel.missing_standard_cost"),
        inv_header_cancel_invalid_site_value("8410", "inv_header.cancel.invalid_site_value",
                "inv_header.cancel.invalid_site_value"),
        inv_header_validate_max_length_invoice_no("8500", "inv_header.validate.max_length.invoice_no", "inv_header.validate.max_length.invoice_no"),
        inv_header_validate_exists_code("8600", "inv_header.validate.exists.code", "inv_header.validate.exists.code"),
        inv_header_validate_exists_ref_code("8601", "inv_header.validate.exists.ref_code", "inv_header.validate.exists.ref_code"),
        inv_header_validate_invalid_request_source_type("8602", "inv_header.validate.invalid.request_source_type", "inv_header.validate.invalid.request_source_type"),
        inv_header_validate_not_equals_request_planning_enabled("8603", "inv_header.validate.not_equals.request_planning_enabled", "inv_header.validate.not_equals.request_planning_enabled"),
        inv_header_validate_update_invalid("8604", "inv_header.validate.update.invalid", "inv_header.validate.update.invalid"),
        inv_header_validate_update_failed("8605", "inv_header.validate.update.failed", "inv_header.validate.update.failed"),
        inv_header_validate_transaction_required("8606", "inv_header.validate.transaction.required", "inv_header.validate.transaction.required"),
        gi_so_source_unavailable("8670", "gi_so.source.unavailable", "gi_so.source.unavailable"),
        gi_so_do_invalid("8671", "gi_so.do.invalid", "gi_so.do.invalid"),
        gi_so_do_mismatch("8672", "gi_so.do.mismatch", "gi_so.do.mismatch"),
        gi_so_do_exceeded("8673", "gi_so.do.exceeded", "gi_so.do.exceeded"),
        gi_so_so_invalid("8674", "gi_so.so.invalid", "gi_so.so.invalid"),
        gi_so_hold_invalid("8675", "gi_so.hold.invalid", "gi_so.hold.invalid"),
        gi_so_hold_missing("8696", "gi_so.hold.missing", "gi_so.hold.missing"),
        gi_so_policy_mismatch("8676", "gi_so.policy.mismatch", "gi_so.policy.mismatch"),
        gi_so_stock_missing("8677", "gi_so.stock.missing", "gi_so.stock.missing"),
        gi_so_stock_insufficient("8678", "gi_so.stock.insufficient", "gi_so.stock.insufficient"),
        gi_so_hold_duplicate("8679", "gi_so.hold.duplicate", "gi_so.hold.duplicate"),
        gi_so_sync_blocked("8680", "gi_so.sync.blocked", "gi_so.sync.blocked"),
        gi_so_usage_rejected("8681", "gi_so.usage.rejected", "gi_so.usage.rejected"),
        gi_so_location_not_supported("8682", "gi_so.location.not_supported", "gi_so.location.not_supported"),
        gi_so_storage_configuration_invalid("8683", "gi_so.storage.configuration.invalid", "gi_so.storage.configuration.invalid"),
        gi_so_warehouse_site_invalid("8693", "gi_so.warehouse.site_invalid", "gi_so.warehouse.site_invalid"),
        gi_so_site_inactive("8695", "gi_so.site_inactive", "gi_so.site_inactive"),
        inv_header_validate_persistence_failed("8607", "inv_header.validate.persistence.failed", "inv_header.validate.persistence.failed"),
        inv_header_validate_datasource_unavailable("8608", "inv_header.validate.datasource.unavailable", "inv_header.validate.datasource.unavailable"),
        inv_header_validate_request_reference_required("11421", "inv_header.validate.request_reference_required.request_source_type", "inv_header.validate.request_reference_required.request_source_type"),
        inv_header_validate_request_claim_not_found("11422", "inv_header.validate.request_claim_not_found.ref_id", "inv_header.validate.request_claim_not_found.ref_id"),

        // Inv Transaction
        inv_transaction_cancel_snapshot_mismatch("6521", "inv_transaction.validate.cancel.snapshot_mismatch", "inv_transaction.validate.cancel.snapshot_mismatch"),
        inv_transaction_validate_not_found_account_id("9000", "inv_transaction.validate.not_found.account_id", "inv_transaction.validate.not_found.account_id"),
        inv_transaction_validate_not_found_check_row_item_unit_base("9001", "inv_transaction.validate.not_found.check_row.item.unit_base", "inv_transaction.validate.not_found.check_row.item.unit_base"),
        inv_transaction_validate_not_found_check_row_lot("9002", "inv_transaction.validate.not_found.check_row.lot", "inv_transaction.validate.not_found.check_row.lot"),
        inv_transaction_validate_not_found_check_row_lot_enough_quantity("9003", "inv_transaction.validate.not_found.check_row.lot.enough_quantity", "inv_transaction.validate.not_found.check_row.lot.enough_quantity"),
        inv_transaction_validate_not_found_check_row_lot_status("9004", "inv_transaction.validate.not_found.check_row.lot_status", "inv_transaction.validate.not_found.check_row.lot_status"),
        inv_transaction_validate_not_found_check_row_warehouse("9005", "inv_transaction.validate.not_found.check_row.warehouse", "inv_transaction.validate.not_found.check_row.warehouse"),
        inv_transaction_validate_not_found_check_row_header_used("9006", "inv_transaction.validate.not_found.check_row.header_used", "inv_transaction.validate.not_found.check_row.header_used"),
        inv_transaction_validate_not_found_check_row_warehouse_enough_available("9006", "inv_transaction.validate.not_found.check_row.warehouse.enough_available", "inv_transaction.validate.not_found.check_row.warehouse.enough_available"),
        inv_transaction_validate_not_found_check_row_has_invoice_ap("9007", "inv_transaction.validate.not_found.check_row.has_invoice_ap", "inv_transaction.validate.not_found.check_row.has_invoice_ap"),
        inv_transaction_validate_not_found_account_id_detail("9008", "inv_transaction.validate.not_found.account_id_detail", "inv_transaction.validate.not_found.account_id_detail"),
        inv_transaction_validate_not_blank_item_id("9010", "inv_transaction.validate.not_blank.item_id", "inv_transaction.validate.not_blank.item_id"),
        inv_transaction_validate_not_blank_site_id("9011", "inv_transaction.validate.not_blank.site_id", "inv_transaction.validate.not_blank.site_id"),
        inv_transaction_validate_not_blank_warehouse_id("9012", "inv_transaction.validate.not_blank.warehouse_id", "inv_transaction.validate.not_blank.warehouse_id"),
        inv_transaction_validate_invalid_avg_cost_negative("9100", "inv_transaction.validate.invalid.avg_cost.negative", "inv_transaction.validate.invalid.avg_cost.negative"),
        inv_transaction_validate_not_found_detail("9101", "inv_transaction.validate.not_found_detail", "inv_transaction.validate.not_found_detail"),
        inv_transaction_validate_not_equals_transfer_lot_quantity("9102", "inv_transaction.validate.not_equals.transfer_lot_quantity", "inv_transaction.validate.not_equals.transfer_lot_quantity"),
        inv_transaction_validate_required_transfer_storage("9103", "inv_transaction.validate.required.transfer_storage", "inv_transaction.validate.required.transfer_storage"),

        // Inv Accounting
        inv_accounting_item_transaction_required("4087", "inv_accounting_item_transaction_required", "inv_accounting_item_transaction_required"),
        inv_accounting_accounting_required("4088", "inv_accounting_accounting_required", "inv_accounting_accounting_required"),
        inv_accounting_type_required("4089", "inv_accounting_type_required", "inv_accounting_type_required"),
        inv_accounting_amount_required("4090", "inv_accounting_amount_required", "inv_accounting_amount_required"),
        inv_accounting_type_invalid("4091", "inv_accounting_type_invalid", "inv_accounting_type_invalid"),
        inv_accounting_item_transaction_not_found("4092", "inv_accounting_item_transaction_not_found", "inv_accounting_item_transaction_not_found"),
        inv_accounting_list_empty("4093", "inv_accounting_list_empty", "inv_accounting_list_empty"),
        inv_accounting_ids_empty("4094", "inv_accounting_ids_empty", "inv_accounting_ids_empty"),
        account_type_not_found("4102", "account_type_not_found", "account_type_not_found"),
        inv_accounting_validate_not_found_account("9200", "inv_accounting.validate.not_found.account", "inv_accounting.validate.not_found.account"),
        inv_accounting_validate_not_found_account_credit("9201", "inv_accounting.validate.not_found.account.credit", "inv_accounting.validate.not_found.account.credit"),
        inv_accounting_validate_not_found_account_debit("9202", "inv_accounting.validate.not_found.account.debit", "inv_accounting.validate.not_found.account.debit"),
        inv_accounting_import_validate_not_found_account("9203", "inv_accounting.import.validate.not_found.account", "inv_accounting.import.validate.not_found.account"),
        inv_accounting_validate_invalid_transfer_pair("9204", "inv_accounting.validate.transfer_pair_title", "inv_accounting.validate.invalid.transfer_pair"),
        inv_accounting_validate_not_found_account_code("9205", "inv_accounting.validate.not_found.account.code", "inv_accounting.validate.not_found.account.code"),
        inv_accounting_account_not_postable("9206", "inv_accounting.account.not_postable", "inv_accounting.account.not_postable"),
        inv_accounting_validate_invalid_transfer_amount("9207", "inv_accounting.validate.transfer_amount_title", "inv_accounting.validate.invalid.transfer_amount"),

        // Inv Audit
        inv_audit_validate_not_found("10000", "inv_audit.validate.not_found", "inv_audit.validate.not_found"),
        inv_audit_validate_reference("10001", "inv_audit.validate.reference", "inv_audit.validate.reference"),
        inv_audit_validate_row("10002", "inv_audit.validate.row", "inv_audit.validate.row"),
        inv_audit_validate_storage("10003", "inv_audit.validate.storage", "inv_audit.validate.storage"),
        inv_audit_validate_limit("10003", "inv_audit.validate.limit", "inv_audit.validate.limit"),
        inv_audit_validate_usage_document("10003", "inv_audit.validate.usage_document", "inv_audit.validate.usage_document"),
        inv_audit_validate_snapshot("10004", "inv_audit.validate.snapshot", "inv_audit.validate.snapshot"),
        inv_audit_validate_options("10005", "inv_audit.validate.options", "inv_audit.validate.options"),
        inv_audit_validate_quantity("10006", "inv_audit.validate.quantity", "inv_audit.validate.quantity"),
        inv_audit_validate_workflow_status("10007", "inv_audit.validate.workflow_status", "inv_audit.validate.workflow_status"),
        inv_audit_validate_direction("10008", "inv_audit.validate.direction", "inv_audit.validate.direction"),
        inv_audit_validate_accounting("10009", "inv_audit.validate.accounting", "inv_audit.validate.accounting"),
        inv_audit_validate_accounting_postable("10013", "inv_audit.validate.accounting_postable", "inv_audit.validate.accounting_postable"),
        inv_audit_validate_lot("10010", "inv_audit.validate.lot", "inv_audit.validate.lot"),
        inv_audit_validate_search("10012", "inv_audit.validate.search", "inv_audit.validate.search"),
        inv_audit_validate_count_quantity("10011", "inv_audit.validate.count_quantity", "inv_audit.validate.count_quantity"),
        inv_audit_duplicate_item_storage("10014", "inv_audit.validate.duplicate_item_storage",
                "inv_audit.validate.duplicate_item_storage"),

        // Site
        site_validate_exists_code("4010", "site_validate_exists_code", "site_validate_exists_code"),
        site_validate_required_code("4011", "site_validate_required_code", "site_validate_required_code"),
        site_validate_required_name("4012", "site_validate_required_name", "site_validate_required_name"),
        site_validate_max_length_code("4013", "site_validate_max_length_code", "site_validate_max_length_code"),
        site_validate_max_length_name("4014", "site_validate_max_length_name", "site_validate_max_length_name"),
        site_validate_not_found_id("11201", "site.validate.not_found.id", "site.validate.not_found.id"),

        // Warehouse
        warehouse_not_in_site("4018", "warehouse_not_in_site", "warehouse_not_in_site"),
        warehouse_not_found_or_inactive("4019", "warehouse_not_found_or_inactive", "warehouse_not_found_or_inactive"),
        warehouse_code_exists("4020", "warehouse_code_exists", "warehouse_code_exists"),
        warehouse_code_required("4021", "warehouse_code_required", "warehouse_code_required"),
        warehouse_name_required("4022", "warehouse_name_required", "warehouse_name_required"),
        warehouse_site_required("4023", "warehouse_site_required", "warehouse_site_required"),
        warehouse_type_required("4024", "warehouse_type_required", "warehouse_type_required"),
        warehouse_invalid_child_type("4025", "warehouse_invalid_child_type", "warehouse_invalid_child_type"),
        warehouse_bin_no_children("4026", "warehouse_bin_no_children", "warehouse_bin_no_children"),
        warehouse_invalid_type("4027", "warehouse_invalid_type", "warehouse_invalid_type"),
        warehouse_dimension_unit_required("4028", "warehouse_dimension_unit_required", "warehouse_dimension_unit_required"),
        warehouse_weight_unit_required("4029", "warehouse_weight_unit_required", "warehouse_weight_unit_required"),
        warehouse_validate_not_found("11000", "warehouse.validate.not_found", "warehouse.validate.not_found"),
        warehouse_validate_not_found_detail("11000", "warehouse.validate.not_found_detail", "warehouse.validate.not_found_detail"),
        warehouse_validate_invalid_type("11100", "warehouse.validate.invalid.type", "warehouse.validate.invalid.type"),
        warehouse_validate_invalid_child_type("11101", "warehouse.validate.invalid.child_type", "warehouse.validate.invalid.child_type"),
        warehouse_validate_invalid_type_no_children("11102", "warehouse.validate.invalid.type.no_children", "warehouse.validate.invalid.type.no_children"),
        warehouse_validate_invalid_type_exceeding_level("11103", "warehouse.validate.invalid.type.exceeding_level", "warehouse.validate.invalid.type.exceeding_level"),
        warehouse_validate_invalid_type_site_used("11104", "warehouse.validate.invalid.type.site_used", "warehouse.validate.invalid.type.site_used"),
        warehouse_validate_not_found_id("11202", "warehouse.validate.not_found.id", "warehouse.validate.not_found.id"),
        warehouse_validate_not_equals_site_id("11203", "warehouse.validate.not_equals.site_id", "warehouse.validate.not_equals.site_id"),

        // Warehouse Location
        warehouse_location_validate_not_found("11104", "warehouse_location.validate.not_found", "warehouse_location.validate.not_found"),
        warehouse_location_validate_invalid_leaf("11105", "warehouse_location.validate.invalid.leaf", "warehouse_location.validate.invalid.leaf"),
        warehouse_location_validate_invalid_parent_has_stock("11106", "warehouse_location.validate.invalid.parent_has_stock", "warehouse_location.validate.invalid.parent_has_stock"),
        warehouse_location_options_query_failed("11123", "warehouse_location.options.query_failed", "warehouse_location.options.query_failed"),
        warehouse_location_options_company_required("11124", "warehouse_location.options.company_required", "warehouse_location.options.company_required"),
        warehouse_location_options_paging_invalid("11125", "warehouse_location.options.paging_invalid", "warehouse_location.options.paging_invalid"),
        warehouse_location_validate_required("11107", "warehouse_location.validate.required", "warehouse_location.validate.required"),
        warehouse_location_validate_site_use_warehouse("11108", "warehouse_location.validate.site_use_warehouse", "warehouse_location.validate.site_use_warehouse"),
        warehouse_location_validate_exists_code("11109", "warehouse_location.validate.exists.code", "warehouse_location.validate.exists.code"),
        warehouse_location_validate_required_code("11110", "warehouse_location.validate.required.code", "warehouse_location.validate.required.code"),
        warehouse_location_validate_required_name("11111", "warehouse_location.validate.required.name", "warehouse_location.validate.required.name"),
        warehouse_location_validate_required_warehouse("11112", "warehouse_location.validate.required.warehouse", "warehouse_location.validate.required.warehouse"),
        warehouse_location_validate_required_type("11113", "warehouse_location.validate.required.type", "warehouse_location.validate.required.type"),
        warehouse_location_validate_invalid_parent_warehouse("11114", "warehouse_location.validate.invalid.parent_warehouse", "warehouse_location.validate.invalid.parent_warehouse"),
        warehouse_location_validate_invalid_child_type("11115", "warehouse_location.validate.invalid.child_type", "warehouse_location.validate.invalid.child_type"),
        warehouse_location_validate_invalid_type_no_children("11116", "warehouse_location.validate.invalid.type.no_children", "warehouse_location.validate.invalid.type.no_children"),
        warehouse_location_validate_invalid_type_exceeding_level("11117", "warehouse_location.validate.invalid.type.exceeding_level", "warehouse_location.validate.invalid.type.exceeding_level"),
        warehouse_location_validate_not_belong_warehouse("11118", "warehouse_location.validate.not_belong_warehouse", "warehouse_location.validate.not_belong_warehouse"),
        warehouse_location_validate_not_equals_site_id("11119", "warehouse_location.validate.not_equals.site_id", "warehouse_location.validate.not_equals.site_id"),
        warehouse_reference_sites_required("11120", "warehouse.reference.sites_required", "warehouse.reference.sites_required"),
        warehouse_reference_locations_required("11121", "warehouse.reference.locations_required", "warehouse.reference.locations_required"),
        warehouse_reference_limit_exceeded("11122", "warehouse.reference.limit_exceeded", "warehouse.reference.limit_exceeded"),

        // Item Location
        item_location_validate_not_enough_on_hand("11119", "item_location.validate.not_enough.on_hand", "item_location.validate.not_enough.on_hand"),

        // Category
        category_type_required("4003", "category_type_required", "category_type_required"),
        category_code_required("4004", "category_code_required", "category_code_required"),
        category_type_code_exits("4005", "category_type_code_exits", "category_type_code_exits"),
        category_name_required("4006", "category_name_required", "category_name_required"),
        category_not_exist_required("4007", "category_not_exist_required", "category_not_exist_required"),

        // Item Transaction
        item_transaction_inv_header_required("4061", "item_transaction_inv_header_required", "item_transaction_inv_header_required"),
        item_transaction_item_id_required("4062", "item_transaction_item_id_required", "item_transaction_item_id_required"),
        item_transaction_quantity_required("4063", "item_transaction_quantity_required", "item_transaction_quantity_required"),
        item_transaction_unit_required("4064", "item_transaction_unit_required", "item_transaction_unit_required"),
        item_transaction_unit_cost_required("4065", "item_transaction_unit_cost_required", "item_transaction_unit_cost_required"),
        item_transaction_list_empty("4066", "item_transaction_list_empty", "item_transaction_list_empty"),

        // Transaction Type
        transaction_type_code_exists("4030", "transaction_type_code_exists", "transaction_type_code_exists"),
        transaction_type_code_required("4031", "transaction_type_code_required", "transaction_type_code_required"),
        transaction_type_name_required("4032", "transaction_type_name_required", "transaction_type_name_required"),
        transaction_type_module_required("4033", "transaction_type_module_required", "transaction_type_module_required"),
        transaction_type_direction_required("4034", "transaction_type_direction_required", "transaction_type_direction_required"),
        trans_type_required("4068", "trans_type_required", "trans_type_required"),
        trans_code_required("4069", "trans_code_required", "trans_code_required"),
        trans_code_not_found("4101", "trans_code_not_found", "trans_code_not_found"),

        // Lot
        lot_transfer_not_enough("3100", "lot_transfer_not_enough", "lot_transfer_not_enough"),
        lot_inv_header_not_found("4070", "lot_inv_header_not_found", "lot_inv_header_not_found"),
        lot_item_not_found("4071", "lot_item_not_found", "lot_item_not_found"),
        lot_item_transaction_empty("4072", "lot_item_transaction_empty", "lot_item_transaction_empty"),
        lot_creation_failed("4073", "lot_creation_failed", "lot_creation_failed"),
        lot_invalid_shelf_life("4074", "lot_invalid_shelf_life", "lot_invalid_shelf_life"),
        lot_invalid_code_pattern("4075", "lot_invalid_code_pattern", "lot_invalid_code_pattern"),
        lot_pattern_missing_sequence("4076", "lot_pattern_missing_sequence", "lot_pattern_missing_sequence"),
        lot_pattern_invalid_chars("4077", "lot_pattern_invalid_chars", "lot_pattern_invalid_chars"),
        lot_not_found("4078", "lot_not_found", "lot_not_found"),
        lot_insufficient_quantity("4079", "lot_insufficient_quantity", "lot_insufficient_quantity"),
        lot_merge_minimum_required("4082", "lot_merge_minimum_required", "lot_merge_minimum_required"),
        lot_merge_incompatible("4083", "lot_merge_incompatible", "lot_merge_incompatible"),
        lot_invalid_adjustment_type("4084", "lot_invalid_adjustment_type", "lot_invalid_adjustment_type"),
        lot_split_sources_required("4085", "lot_split_sources_required", "lot_split_sources_required"),
        lot_split_items_required("4086", "lot_split_items_required", "lot_split_items_required"),

        // Code Generator
        code_generator_not_found("4080", "code_generator_not_found", "code_generator_not_found"),
        code_generator_already_exists("4081", "code_generator_already_exists", "code_generator_already_exists"),

        // Other Validation
        import_error("3000", "import_error", "import_error"),
        not_found("3001", "not_found", "not_found"),
        code_not_update("3002", "code_not_update", "code_not_update"),
        event_not_found("4001", "event_not_found", "event_not_found"),
        calculator_method_not_found("4002", "calculator_method_not_found", "calculator_method_not_found"),
        type_required("4092", "type_required", "type_required"),
        entity_required("4094", "entity_required", "entity_required"),
        invalid_request("4098", "inv_header_not_init", "invalid_request"),

        // Item Packaging
        item_packaging_import_id_required("12001", "item_packaging.import.id.required", "item_packaging.import.id.required"),
        item_packaging_import_id_duplicate("12002", "item_packaging.import.id.duplicate", "item_packaging.import.id.duplicate"),
        item_packaging_import_code_duplicate("12003", "item_packaging.import.code.duplicate", "item_packaging.import.code.duplicate"),
        item_packaging_import_barcode_duplicate("12004", "item_packaging.import.barcode.duplicate", "item_packaging.import.barcode.duplicate"),
        item_packaging_import_create_only_exists("12005", "item_packaging.import.create_only.exists", "item_packaging.import.create_only.exists"),
        item_packaging_import_update_only_not_found("12006", "item_packaging.import.update_only.not_found", "item_packaging.import.update_only.not_found"),
        item_packaging_barcode_exists("12007", "item_packaging.validate.barcode.exists", "item_packaging.validate.barcode.exists"),
        item_packaging_item_not_found("12008", "item_packaging.validate.item.not_found", "item_packaging.validate.item.not_found"),
        item_packaging_default_receiving_duplicate("12009", "item_packaging.validate.default_receiving.duplicate", "item_packaging.validate.default_receiving.duplicate"),
        item_packaging_default_picking_duplicate("12010", "item_packaging.validate.default_picking.duplicate", "item_packaging.validate.default_picking.duplicate"),
        item_packaging_default_shipping_duplicate("12011", "item_packaging.validate.default_shipping.duplicate", "item_packaging.validate.default_shipping.duplicate"),
        item_packaging_item_code_required("12012", "item_packaging.validate.item_code.required", "item_packaging.validate.item_code.required"),
        item_packaging_uom_required("12013", "item_packaging.validate.uom.required", "item_packaging.validate.uom.required"),
        item_packaging_type_required("12014", "item_packaging.validate.type.required", "item_packaging.validate.type.required"),
        item_packaging_barcode_source_required("12015", "item_packaging.validate.barcode_source.required", "item_packaging.validate.barcode_source.required"),
        item_packaging_barcode_type_required("12016", "item_packaging.validate.barcode_type.required", "item_packaging.validate.barcode_type.required"),
        item_packaging_type_invalid("12017", "item_packaging.validate.type.invalid", "item_packaging.validate.type.invalid"),
        item_packaging_barcode_source_invalid("12018", "item_packaging.validate.barcode_source.invalid", "item_packaging.validate.barcode_source.invalid"),
        item_packaging_barcode_type_invalid("12019", "item_packaging.validate.barcode_type.invalid", "item_packaging.validate.barcode_type.invalid"),
        item_packaging_external_barcode_required("12020", "item_packaging.validate.external_barcode.required", "item_packaging.validate.external_barcode.required"),
        item_packaging_uom_exchange_not_found("12021", "item_packaging.validate.uom_exchange.not_found", "item_packaging.validate.uom_exchange.not_found"),
        item_packaging_dimension_incomplete("12022", "item_packaging.validate.dimension.incomplete", "item_packaging.validate.dimension.incomplete"),
        item_packaging_dimension_positive("12023", "item_packaging.validate.dimension.positive", "item_packaging.validate.dimension.positive"),
        item_packaging_dimension_uom_invalid("12024", "item_packaging.validate.dimension_uom.invalid", "item_packaging.validate.dimension_uom.invalid"),
        item_packaging_weight_uom_invalid("12025", "item_packaging.validate.weight_uom.invalid", "item_packaging.validate.weight_uom.invalid"),
        item_packaging_gross_weight_less_than_net("12026", "item_packaging.validate.gross_weight.less_than_net", "item_packaging.validate.gross_weight.less_than_net"),
        item_packaging_weight_invalid("12027", "item_packaging.validate.weight.invalid", "item_packaging.validate.weight.invalid"),
        item_packaging_transaction_not_found("12028", "item_packaging.transaction.not_found", "item_packaging.transaction.not_found"),
        item_packaging_transaction_item_mismatch("12029", "item_packaging.transaction.item.mismatch", "item_packaging.transaction.item.mismatch"),
        item_packaging_transaction_uom_mismatch("12030", "item_packaging.transaction.uom.mismatch", "item_packaging.transaction.uom.mismatch"),
        item_packaging_transaction_barcode_mismatch("12031", "item_packaging.transaction.barcode.mismatch", "item_packaging.transaction.barcode.mismatch"),

        // Serial
        // Giao dich cot loi
        serial_validate_not_found_transaction("15001", "serial.validate.transaction.not_found", "serial.validate.transaction.not_found"),
        serial_validate_not_found_transaction_history("15002", "serial.validate.transaction_history.not_found", "serial.validate.transaction_history.not_found"),
        // Huy chung tu
        serial_validate_cancel_not_found_source_header("15003", "serial.validate.cancel.source_header.not_found", "serial.validate.cancel.source_header.not_found"),
        serial_validate_cancel_not_found_transaction("15004", "serial.validate.cancel.transaction.not_found", "serial.validate.cancel.transaction.not_found"),
        serial_validate_cancel_not_found_inventory("15005", "serial.validate.cancel.inventory.not_found", "serial.validate.cancel.inventory.not_found"),
        serial_validate_cancel_inventory_exists("15006", "serial.validate.cancel.inventory.exists", "serial.validate.cancel.inventory.exists"),
        serial_validate_cancel_not_found_master("15007", "serial.validate.cancel.master.not_found", "serial.validate.cancel.master.not_found"),
        // Import du lieu
        serial_validate_import_not_found_header("15008", "serial.validate.import.header.not_found", "serial.validate.import.header.not_found"),
        serial_validate_import_invalid_header_type("15009", "serial.validate.import.header_type.invalid", "serial.validate.import.header_type.invalid"),
        serial_validate_import_not_found_draft("15010", "serial.validate.import.draft.not_found", "serial.validate.import.draft.not_found"),
        serial_validate_import_not_found_transaction("15011", "serial.validate.import.transaction.not_found", "serial.validate.import.transaction.not_found"),
        serial_validate_import_not_enough_quantity("15012", "serial.validate.import.quantity.not_enough", "serial.validate.import.quantity.not_enough"),
        serial_validate_import_not_found_master("15013", "serial.validate.import.master.not_found", "serial.validate.import.master.not_found"),
        serial_validate_import_required_item_code("15014", "serial.validate.import.item_code.required", "serial.validate.import.item_code.required"),
        serial_validate_import_required_serial_code("15015", "serial.validate.import.serial_code.required", "serial.validate.import.serial_code.required"),
        serial_validate_import_duplicate_serial_code("15016", "serial.validate.import.serial_code.duplicate", "serial.validate.import.serial_code.duplicate"),
        serial_validate_import_not_found_item("15017", "serial.validate.import.item.not_found", "serial.validate.import.item.not_found"),
        serial_validate_import_item_not_required("15018", "serial.validate.import.item.not_required", "serial.validate.import.item.not_required"),
        // Ton kho, hang hoa va so luong dung chung
        serial_validate_exists_code("15019", "serial.validate.code.exists", "serial.validate.code.exists"),
        serial_validate_not_enough_inventory("15020", "serial.validate.inventory.not_enough", "serial.validate.inventory.not_enough"),
        serial_validate_not_found_lot_transaction("15021", "serial.validate.lot_transaction.not_found", "serial.validate.lot_transaction.not_found"),
        serial_validate_required_quantity("15022", "serial.validate.quantity.required", "serial.validate.quantity.required"),
        serial_validate_invalid_quantity_positive("15023", "serial.validate.quantity.positive", "serial.validate.quantity.positive"),
        serial_validate_invalid_quantity_integer("15024", "serial.validate.quantity.integer", "serial.validate.quantity.integer"),
        serial_validate_required_item_id("15025", "serial.validate.item_id.required", "serial.validate.item_id.required"),
        serial_validate_not_found_item("15026", "serial.validate.item.not_found", "serial.validate.item.not_found"),
        // Dieu chuyen
        serial_validate_transfer_required_ref_code("15027", "serial.validate.transfer.ref_code.required", "serial.validate.transfer.ref_code.required"),
        serial_validate_transfer_required_source("15028", "serial.validate.transfer.source.required", "serial.validate.transfer.source.required"),
        serial_validate_transfer_required_target("15029", "serial.validate.transfer.target.required", "serial.validate.transfer.target.required"),
        serial_validate_transfer_invalid_pair("15030", "serial.validate.transfer.pair.invalid", "serial.validate.transfer.pair.invalid"),
        serial_validate_transfer_transaction_mismatch("15031", "serial.validate.transfer.transaction.mismatch", "serial.validate.transfer.transaction.mismatch"),
        serial_validate_transfer_not_found_transaction("15032", "serial.validate.transfer.transaction.not_found", "serial.validate.transfer.transaction.not_found"),
        serial_validate_transfer_item_mismatch("15033", "serial.validate.transfer.item.mismatch", "serial.validate.transfer.item.mismatch"),
        serial_validate_transfer_quantity_mismatch("15034", "serial.validate.transfer.quantity.mismatch", "serial.validate.transfer.quantity.mismatch"),
        // Mo rong import va huy chung tu; ma loi la hop dong on dinh
        serial_validate_inventory_position_changed("15035", "serial.validate.inventory.position_changed", "serial.validate.inventory.position_changed"),
        serial_validate_import_not_found_item_draft("15036", "serial.validate.import.item_draft.not_found", "serial.validate.import.item_draft.not_found"),
        serial_validate_import_invalid_serial_code("15037", "serial.validate.import.serial_code.invalid", "serial.validate.import.serial_code.invalid"),
        serial_validate_cancel_invalid_transaction_type("15038", "serial.validate.cancel.transaction_type.invalid", "serial.validate.cancel.transaction_type.invalid"),
        serial_validate_cancel_history_mismatch("15039", "serial.validate.cancel.history.mismatch", "serial.validate.cancel.history.mismatch"),
        // Dong thoi va luu tru
        serial_validate_reservation_conflict("15040", "serial.validate.reservation.conflict", "serial.validate.reservation.conflict"),
        serial_validate_transaction_required("15041", "serial.validate.transaction.required", "serial.validate.transaction.required"),
        serial_validate_datasource_unavailable("15042", "serial.validate.datasource.unavailable", "serial.validate.datasource.unavailable"),
        serial_validate_inventory_read_failed("15043", "serial.validate.inventory.read.failed", "serial.validate.inventory.read.failed"),
        serial_validate_inventory_delete_failed("15044", "serial.validate.inventory.delete.failed", "serial.validate.inventory.delete.failed"),
        serial_validate_inventory_update_failed("15045", "serial.validate.inventory.update.failed", "serial.validate.inventory.update.failed"),
        serial_validate_persistence_write_failed("15046", "serial.validate.persistence.write.failed", "serial.validate.persistence.write.failed"),
        serial_validate_persistence_update_failed("15047", "serial.validate.persistence.update.failed", "serial.validate.persistence.update.failed"),
        serial_validate_persistence_duplicate("15048", "serial.validate.persistence.duplicate", "serial.validate.persistence.duplicate"),
        serial_validate_sequence_allocate_failed("15049", "serial.validate.sequence.allocate.failed", "serial.validate.sequence.allocate.failed"),
        // Mo rong import va nhap kho
        serial_validate_import_too_many_quantity("15050", "serial.validate.import.quantity.too_many", "serial.validate.import.quantity.too_many"),
        serial_validate_import_system_item("15051", "serial.validate.import.item.system", "serial.validate.import.item.system"),
        serial_validate_receipt_supplier_code_required("15052", "serial.validate.receipt.supplier_code.required", "serial.validate.receipt.supplier_code.required"),
        serial_validate_receipt_supplier_pool_not_enough("15098", "serial.validate.receipt.supplier_pool.not_enough", "serial.validate.receipt.supplier_pool.not_enough"),
        serial_validate_import_concurrent_changed("15053", "serial.validate.import.concurrent.changed", "serial.validate.import.concurrent.changed"),
        serial_validate_receipt_concurrent_changed("15054", "serial.validate.receipt.concurrent.changed", "serial.validate.receipt.concurrent.changed"),
        // Dieu phoi handler
        serial_validate_command_required("15055", "serial.validate.command.required", "serial.validate.command.required"),
        serial_validate_context_required("15056", "serial.validate.context.required", "serial.validate.context.required"),
        serial_validate_header_required("15057", "serial.validate.header.required", "serial.validate.header.required"),
        serial_validate_operation_required("15058", "serial.validate.operation.required", "serial.validate.operation.required"),
        serial_validate_action_required("15059", "serial.validate.action.required", "serial.validate.action.required"),
        serial_validate_handler_not_found("15060", "serial.validate.handler.not_found", "serial.validate.handler.not_found"),
        serial_validate_handler_duplicate("15061", "serial.validate.handler.duplicate", "serial.validate.handler.duplicate"),
        serial_validate_handler_action_unsupported("15062", "serial.validate.handler.action.unsupported", "serial.validate.handler.action.unsupported"),
        // Giu serial xuat kho va dieu chuyen
        serial_validate_issue_reservation_mismatch("15063", "serial.validate.issue.reservation.mismatch", "serial.validate.issue.reservation.mismatch"),
        serial_validate_transfer_reservation_mismatch("15064", "serial.validate.transfer.reservation.mismatch", "serial.validate.transfer.reservation.mismatch"),
        // Doi soat snapshot va truy van
        serial_validate_snapshot_header_not_found("15065", "serial.validate.snapshot.header.not_found", "serial.validate.snapshot.header.not_found"),
        serial_validate_snapshot_operation_unsupported("15066", "serial.validate.snapshot.operation.unsupported", "serial.validate.snapshot.operation.unsupported"),
        serial_validate_query_master_not_found("15067", "serial.validate.query.master.not_found", "serial.validate.query.master.not_found"),
        // Sinh ma he thong
        serial_validate_generate_failed("15068", "serial.validate.generate.failed", "serial.validate.generate.failed"),
        serial_validate_generate_quantity_mismatch("15069", "serial.validate.generate.quantity.mismatch", "serial.validate.generate.quantity.mismatch"),
        serial_validate_generate_code_invalid("15070", "serial.validate.generate.code.invalid", "serial.validate.generate.code.invalid"),
        serial_validate_generate_code_duplicate("15071", "serial.validate.generate.code.duplicate", "serial.validate.generate.code.duplicate"),
        // Chon serial chi dinh
        serial_validate_selection_serial_code_required("15072", "serial.validate.selection.serial_code.required", "serial.validate.selection.serial_code.required"),
        serial_validate_selection_serial_code_invalid("15073", "serial.validate.selection.serial_code.invalid", "serial.validate.selection.serial_code.invalid"),
        serial_validate_selection_serial_code_duplicate("15074", "serial.validate.selection.serial_code.duplicate", "serial.validate.selection.serial_code.duplicate"),
        serial_validate_selection_serial_not_found("15075", "serial.validate.selection.serial.not_found", "serial.validate.selection.serial.not_found"),
        serial_validate_selection_inventory_not_found("15076", "serial.validate.selection.inventory.not_found", "serial.validate.selection.inventory.not_found"),
        serial_validate_selection_item_mismatch("15077", "serial.validate.selection.item.mismatch", "serial.validate.selection.item.mismatch"),
        serial_validate_selection_transaction_mismatch("15078", "serial.validate.selection.transaction.mismatch", "serial.validate.selection.transaction.mismatch"),
        serial_validate_selection_position_mismatch("15079", "serial.validate.selection.position.mismatch", "serial.validate.selection.position.mismatch"),
        serial_validate_selection_quantity_mismatch("15080", "serial.validate.selection.quantity.mismatch", "serial.validate.selection.quantity.mismatch"),

        // Khong gian ma va bien doi serial
        serial_validate_namespace_ambiguous("15081", "serial.validate.namespace.ambiguous", "serial.validate.namespace.ambiguous"),
        serial_validate_transformation_request_required("15082", "serial.validate.transformation.request.required", "serial.validate.transformation.request.required"),
        serial_validate_transformation_code_required("15083", "serial.validate.transformation.code.required", "serial.validate.transformation.code.required"),
        serial_validate_transformation_code_invalid("15084", "serial.validate.transformation.code.invalid", "serial.validate.transformation.code.invalid"),
        serial_validate_transformation_code_duplicate("15085", "serial.validate.transformation.code.duplicate", "serial.validate.transformation.code.duplicate"),
        serial_validate_transformation_serial_not_found("15086", "serial.validate.transformation.serial.not_found", "serial.validate.transformation.serial.not_found"),
        serial_validate_transformation_serial_ambiguous("15087", "serial.validate.transformation.serial.ambiguous", "serial.validate.transformation.serial.ambiguous"),
        serial_validate_transformation_source_not_available("15088", "serial.validate.transformation.source.not_available", "serial.validate.transformation.source.not_available"),
        serial_validate_transformation_source_not_consumed("15089", "serial.validate.transformation.source.not_consumed", "serial.validate.transformation.source.not_consumed"),
        serial_validate_transformation_target_not_available("15090", "serial.validate.transformation.target.not_available", "serial.validate.transformation.target.not_available"),
        serial_validate_transformation_cardinality_invalid("15092", "serial.validate.transformation.cardinality.invalid", "serial.validate.transformation.cardinality.invalid"),
        serial_validate_transformation_reservation_exists("15093", "serial.validate.transformation.reservation.exists", "serial.validate.transformation.reservation.exists"),
        serial_validate_transformation_concurrent_changed("15094", "serial.validate.transformation.concurrent.changed", "serial.validate.transformation.concurrent.changed"),
        serial_validate_transformation_reason_too_long("15095", "serial.validate.transformation.reason.too_long", "serial.validate.transformation.reason.too_long"),
        serial_validate_transformation_already_linked("15096", "serial.validate.transformation.already_linked", "serial.validate.transformation.already_linked"),
        // Snapshot cau hinh Item
        serial_validate_policy_concurrent_changed("15097", "serial.validate.policy.concurrent.changed", "serial.validate.policy.concurrent.changed"),
        serial_validate_policy_snapshot_update_failed("15101", "serial.validate.policy.snapshot.update.failed", "serial.validate.policy.snapshot.update.failed"),
        // Dinh danh bat buoc khi duyet nhap kho
        serial_validate_receipt_system_code_required("15099", "serial.validate.receipt.system_code.required", "serial.validate.receipt.system_code.required"),
        // Dinh dang ma hang hoa trong import supplier
        serial_validate_import_invalid_item_code("15100", "serial.validate.import.item_code.invalid", "serial.validate.import.item_code.invalid"),

        // WMS Config
        wms_config_validate_not_equals_enable_warehouse_logistics("11307", "wms_config.validate.not_equals.enable_warehouse_logistics", "wms_config.validate.not_equals.enable_warehouse_logistics"),
        wms_config_validate_not_equals_enable_request_planning("11323", "wms_config.validate.not_equals.enable_request_planning", "wms_config.validate.not_equals.enable_request_planning"),
        wms_config_validate_invalid_put_away_creation_mode("11331", "wms_config.validate.invalid.put_away_creation_mode", "wms_config.validate.invalid.put_away_creation_mode"),
        wms_config_validate_invalid_picking_location_mode("11334", "wms_config.validate.invalid.picking_location_mode", "wms_config.validate.invalid.picking_location_mode"),
        wms_config_validate_not_equals_enable_allocation("11341", "wms_config.validate.not_equals.enable_allocation", "wms_config.validate.not_equals.enable_allocation"),

        // WMS Lock
        wms_lock_validate_invalid_key("11310", "wms_lock.validate.invalid.key", "wms_lock.validate.invalid.key"),
        wms_lock_validate_invalid_retry("11311", "wms_lock.validate.invalid.retry", "wms_lock.validate.invalid.retry"),

        // WMS Request
        wms_request_validate_not_blank_header("11400", "wms_request.validate.not_blank.header", "wms_request.validate.not_blank.header"),
        wms_request_validate_not_blank_lines("11401", "wms_request.validate.not_blank.lines", "wms_request.validate.not_blank.lines"),
        wms_request_validate_not_found_data("11402", "wms_request.validate.not_found.data", "wms_request.validate.not_found.data"),
        wms_request_validate_exists_code("11403", "wms_request.validate.exists.code", "wms_request.validate.exists.code"),
        wms_request_validate_invalid_status("11404", "wms_request.validate.invalid.status", "wms_request.validate.invalid.status"),
        wms_request_validate_not_found_handler("11405", "wms_request.validate.not_found.handler", "wms_request.validate.not_found.handler"),
        wms_request_validate_invalid_workflow_start("11406", "wms_request.validate.invalid.workflow_start", "wms_request.validate.invalid.workflow_start"),
        wms_request_validate_invalid_type("11418", "wms_request.validate.invalid.type", "wms_request.validate.invalid.type"),
        wms_request_validate_invalid_mode("11420", "wms_request.validate.invalid.mode", "wms_request.validate.invalid.mode"),
        wms_request_validate_active_claim_exists("11427", "wms_request.validate.active_claim_exists.id", "wms_request.validate.active_claim_exists.id"),
        wms_request_validate_not_enough_stock("11428", "wms_request.validate.not_enough_stock.quantity", "wms_request.validate.not_enough_stock.quantity"),

        // WMS Request Line
        wms_request_line_validate_not_found_id("11407", "wms_request_line.validate.not_found.id", "wms_request_line.validate.not_found.id"),
        wms_request_line_validate_not_blank_ref_id("11408", "wms_request_line.validate.not_blank.ref_id", "wms_request_line.validate.not_blank.ref_id"),
        wms_request_line_validate_not_blank_ref_header_code("11409", "wms_request_line.validate.not_blank.ref_header_code", "wms_request_line.validate.not_blank.ref_header_code"),
        wms_request_line_validate_not_equals_ref_header_code("11410", "wms_request_line.validate.not_equals.ref_header_code", "wms_request_line.validate.not_equals.ref_header_code"),
        wms_request_line_validate_not_equals_item_id("11411", "wms_request_line.validate.not_equals.item_id", "wms_request_line.validate.not_equals.item_id"),
        wms_request_line_validate_not_equals_site_id("11412", "wms_request_line.validate.not_equals.site_id", "wms_request_line.validate.not_equals.site_id"),
        wms_request_line_validate_not_equals_warehouse_id("11413", "wms_request_line.validate.not_equals.warehouse_id", "wms_request_line.validate.not_equals.warehouse_id"),
        wms_request_line_validate_not_equals_location_id("11414", "wms_request_line.validate.not_equals.location_id", "wms_request_line.validate.not_equals.location_id"),
        wms_request_line_validate_not_equals_lot_id("11415", "wms_request_line.validate.not_equals.lot_id", "wms_request_line.validate.not_equals.lot_id"),
        wms_request_line_validate_not_equals_unit("11416", "wms_request_line.validate.not_equals.unit", "wms_request_line.validate.not_equals.unit"),
        wms_request_line_validate_invalid_remaining_quantity("11417", "wms_request_line.validate.invalid.remaining_quantity", "wms_request_line.validate.invalid.remaining_quantity"),
        wms_request_line_validate_not_found_item_code("11419", "wms_request_line.validate.not_found.item_code", "wms_request_line.validate.not_found.item_code"),

        // WMS Task
        wms_task_validate_not_blank_header("11300", "wms_task.validate.not_blank.header", "wms_task.validate.not_blank.header"),
        wms_task_validate_not_blank_lines("11301", "wms_task.validate.not_blank.lines", "wms_task.validate.not_blank.lines"),
        wms_task_validate_not_found_id("11302", "wms_task.validate.not_found.id", "wms_task.validate.not_found.id"),
        wms_task_validate_invalid_status("11303", "wms_task.validate.invalid.status", "wms_task.validate.invalid.status"),
        wms_task_validate_invalid_state("11304", "wms_task.validate.invalid.state", "wms_task.validate.invalid.state"),
        wms_task_validate_not_found_handler("11306", "wms_task.validate.not_found.handler", "wms_task.validate.not_found.handler"),
        wms_task_validate_not_found_source("11308", "wms_task.validate.not_found.source", "wms_task.validate.not_found.source"),
        wms_task_validate_not_exists_source_lines("11309", "wms_task.validate.not_exists.source_lines", "wms_task.validate.not_exists.source_lines"),
        wms_task_validate_invalid_source_type("11312", "wms_task.validate.invalid.source_type", "wms_task.validate.invalid.source_type"),
        wms_task_validate_invalid_source_status("11313", "wms_task.validate.invalid.source_status", "wms_task.validate.invalid.source_status"),
        wms_task_validate_not_blank_executions("11320", "wms_task.validate.not_blank.executions", "wms_task.validate.not_blank.executions"),
        wms_task_validate_invalid_type("11337", "wms_task.validate.invalid.type", "wms_task.validate.invalid.type"),

        // WMS Task Line
        wms_task_line_validate_not_found_id("11305", "wms_task_line.validate.not_found.id", "wms_task_line.validate.not_found.id"),
        wms_task_line_validate_invalid_remaining_quantity("11314", "wms_task_line.validate.invalid.remaining_quantity", "wms_task_line.validate.invalid.remaining_quantity"),
        wms_task_line_validate_not_blank_from_location_id("11315", "wms_task_line.validate.not_blank.from_location_id", "wms_task_line.validate.not_blank.from_location_id"),
        wms_task_line_validate_not_blank_to_location_id("11316", "wms_task_line.validate.not_blank.to_location_id", "wms_task_line.validate.not_blank.to_location_id"),
        wms_task_line_validate_duplicate_execution("11317", "wms_task_line.validate.duplicate.execution", "wms_task_line.validate.duplicate.execution"),
        wms_task_line_validate_not_equals_location_id("11318", "wms_task_line.validate.not_equals.location_id", "wms_task_line.validate.not_equals.location_id"),
        wms_task_line_validate_invalid_executed_quantity("11319", "wms_task_line.validate.invalid.executed_quantity", "wms_task_line.validate.invalid.executed_quantity"),
        wms_task_line_validate_not_blank_ref_id("11321", "wms_task_line.validate.not_blank.ref_id", "wms_task_line.validate.not_blank.ref_id"),
        wms_task_line_validate_not_found_source("11322", "wms_task_line.validate.not_found.source", "wms_task_line.validate.not_found.source"),
        wms_task_line_validate_not_equals_ref_header_code("11324", "wms_task_line.validate.not_equals.ref_header_code", "wms_task_line.validate.not_equals.ref_header_code"),
        wms_task_line_validate_not_equals_item_id("11325", "wms_task_line.validate.not_equals.item_id", "wms_task_line.validate.not_equals.item_id"),
        wms_task_line_validate_not_equals_site_id("11326", "wms_task_line.validate.not_equals.site_id", "wms_task_line.validate.not_equals.site_id"),
        wms_task_line_validate_not_equals_warehouse_id("11327", "wms_task_line.validate.not_equals.warehouse_id", "wms_task_line.validate.not_equals.warehouse_id"),
        wms_task_line_validate_not_equals_lot_id("11328", "wms_task_line.validate.not_equals.lot_id", "wms_task_line.validate.not_equals.lot_id"),
        wms_task_line_validate_not_equals_from_location_id("11329", "wms_task_line.validate.not_equals.from_location_id", "wms_task_line.validate.not_equals.from_location_id"),
        wms_task_line_validate_not_equals_ref_type("11330", "wms_task_line.validate.not_equals.ref_type", "wms_task_line.validate.not_equals.ref_type"),
        wms_task_line_validate_invalid_quantity("11338", "wms_task_line.validate.invalid.quantity", "wms_task_line.validate.invalid.quantity"),
        wms_task_line_validate_not_blank_unit("11339", "wms_task_line.validate.not_blank.unit", "wms_task_line.validate.not_blank.unit"),
        wms_task_line_validate_not_found_item_code("11340", "wms_task_line.validate.not_found.item_code", "wms_task_line.validate.not_found.item_code"),

        // WMS Picking
        wms_picking_validate_required_idempotency_key("11332", "wms_picking.validate.required.idempotency_key", "wms_picking.validate.required.idempotency_key"),
        wms_picking_validate_duplicate_idempotency_key("11333", "wms_picking.validate.duplicate.idempotency_key", "wms_picking.validate.duplicate.idempotency_key"),
        wms_picking_validate_required_execution_code("11335", "wms_picking.validate.required.execution_code", "wms_picking.validate.required.execution_code"),
        wms_picking_validate_duplicate_execution_code("11336", "wms_picking.validate.duplicate.execution_code", "wms_picking.validate.duplicate.execution_code"),

        // WMS Fulfillment
        wms_fulfillment_validate_duplicate_claim("11423", "wms_fulfillment.validate.duplicate_claim.id", "wms_fulfillment.validate.duplicate_claim.id"),
        wms_fulfillment_validate_exceed_remaining("11424", "wms_fulfillment.validate.exceed_remaining.quantity", "wms_fulfillment.validate.exceed_remaining.quantity"),
        wms_fulfillment_validate_invalid_state("11425", "wms_fulfillment.validate.invalid_state.state", "wms_fulfillment.validate.invalid_state.state"),

        // WMS Inbound
        wms_inbound_validate_invalid_request("11445", "wms_inbound.validate.invalid_request", "wms_inbound.validate.invalid_request"),
        wms_inbound_validate_required_reason("11446", "wms_inbound.validate.required_reason", "wms_inbound.validate.required_reason"),
        wms_inbound_validate_active_gr("11447", "wms_inbound.validate.active_gr", "wms_inbound.validate.active_gr"),
        wms_inbound_validate_no_received_quantity("11448", "wms_inbound.validate.no_received_quantity", "wms_inbound.validate.no_received_quantity"),
        wms_inbound_validate_no_remaining_quantity("11449", "wms_inbound.validate.no_remaining_quantity", "wms_inbound.validate.no_remaining_quantity"),

        // WMS Outbound
        wms_outbound_validate_invalid_request("11429", "wms_outbound.validate.invalid_request", "wms_outbound.validate.invalid_request"),
        wms_outbound_validate_partial_close_disabled("11430", "wms_outbound.validate.partial_close_disabled", "wms_outbound.validate.partial_close_disabled"),
        wms_outbound_validate_required_reason("11431", "wms_outbound.validate.required_reason", "wms_outbound.validate.required_reason"),
        wms_outbound_validate_active_fulfillment("11432", "wms_outbound.validate.active_fulfillment", "wms_outbound.validate.active_fulfillment"),
        wms_outbound_validate_invalid_amendment("11433", "wms_outbound.validate.invalid_amendment", "wms_outbound.validate.invalid_amendment"),
        wms_outbound_validate_pending_amendment("11434", "wms_outbound.validate.pending_amendment", "wms_outbound.validate.pending_amendment"),
        wms_outbound_validate_quantity_below_claimed("11435", "wms_outbound.validate.quantity_below_claimed", "wms_outbound.validate.quantity_below_claimed"),
        wms_outbound_validate_invalid_variance("11436", "wms_outbound.validate.invalid_variance", "wms_outbound.validate.invalid_variance"),
        wms_outbound_validate_pending_variance("11437", "wms_outbound.validate.pending_variance", "wms_outbound.validate.pending_variance"),
        wms_outbound_validate_over_issue_disabled("11438", "wms_outbound.validate.over_issue_disabled", "wms_outbound.validate.over_issue_disabled"),
        wms_outbound_validate_partial_issue_disabled("11439", "wms_outbound.validate.partial_issue_disabled", "wms_outbound.validate.partial_issue_disabled"),
        wms_outbound_validate_quantity_below_picked("11440", "wms_outbound.validate.quantity_below_picked", "wms_outbound.validate.quantity_below_picked"),

        // WMS Transfer Request
        wms_transfer_request_validate_required_source("11441", "wms_transfer_request.validate.required_source", "wms_transfer_request.validate.required_source"),
        wms_transfer_request_validate_required_target("11442", "wms_transfer_request.validate.required_target", "wms_transfer_request.validate.required_target"),
        wms_transfer_request_validate_source_lot_scope("11443", "wms_transfer_request.validate.source_lot_scope", "wms_transfer_request.validate.source_lot_scope"),
        wms_transfer_request_validate_executed_quantity("11444", "wms_transfer_request.validate.executed_quantity", "wms_transfer_request.validate.executed_quantity"),

        // Inventory Balance Report
        inventory_balance_report_company_required("14001", "inventory_balance_report.company.required", "inventory_balance_report.company.required"),
        inventory_balance_report_invalid_period("14002", "inventory_balance_report.period.invalid", "inventory_balance_report.period.invalid"),
        inventory_balance_report_invalid_sort_direction("14003", "inventory_balance_report.sort_direction.invalid", "inventory_balance_report.sort_direction.invalid"),

        // Item History Report
        item_history_report_company_required("14004", "item_history_report.company.required", "item_history_report.company.required"),
        item_history_report_invalid_period("14005", "item_history_report.period.invalid", "item_history_report.period.invalid"),
        item_history_report_invalid_sort_direction("14006", "item_history_report.sort_direction.invalid", "item_history_report.sort_direction.invalid"),

        // Slow Moving Inventory Report
        slow_moving_inventory_report_company_required("14007", "slow_moving_inventory_report.company.required", "slow_moving_inventory_report.company.required"),
        slow_moving_inventory_report_to_date_required("14008", "slow_moving_inventory_report.to_date.required", "slow_moving_inventory_report.to_date.required"),
        slow_moving_inventory_report_days_invalid("14009", "slow_moving_inventory_report.days.invalid", "slow_moving_inventory_report.days.invalid"),
        slow_moving_inventory_report_checkpoint_not_found("14010", "slow_moving_inventory_report.checkpoint.not_found", "slow_moving_inventory_report.checkpoint.not_found"),

        // Inventory Alert Report
        inventory_alert_report_company_required("14011", "inventory_alert_report.company.required", "inventory_alert_report.company.required"),
        inventory_alert_report_period_required("14012", "inventory_alert_report.period.required", "inventory_alert_report.period.required"),
        inventory_alert_report_to_date_required("14012", "inventory_alert_report.to_date.required", "inventory_alert_report.to_date.required"),
        inventory_alert_report_checkpoint_not_found("14013", "inventory_alert_report.checkpoint.not_found", "inventory_alert_report.checkpoint.not_found"),
        inventory_alert_report_period_invalid("14013", "inventory_alert_report.period.invalid", "inventory_alert_report.period.invalid"),

        // Closing Stock V2 Report
        closing_stock_v2_report_request_required("14014", "closing_stock_v2_report.request.required", "closing_stock_v2_report.request.required"),
        closing_stock_v2_report_from_date_required("14015", "closing_stock_v2_report.from_date.required", "closing_stock_v2_report.from_date.required"),
        closing_stock_v2_report_to_date_required("14016", "closing_stock_v2_report.to_date.required", "closing_stock_v2_report.to_date.required"),

        // Inventory Movement Site Report
        inventory_movement_site_report_request_required("14017", "inventory_movement_site_report.request.required", "inventory_movement_site_report.request.required"),
        inventory_movement_site_report_from_date_required("14018", "inventory_movement_site_report.from_date.required", "inventory_movement_site_report.from_date.required"),
        inventory_movement_site_report_to_date_required("14019", "inventory_movement_site_report.to_date.required", "inventory_movement_site_report.to_date.required"),

        // Inventory Movement Summary Report
        inventory_movement_summary_report_request_required("14020", "inventory_movement_summary_report.request.required", "inventory_movement_summary_report.request.required"),
        inventory_movement_summary_report_from_date_required("14021", "inventory_movement_summary_report.from_date.required", "inventory_movement_summary_report.from_date.required"),
        inventory_movement_summary_report_to_date_required("14022", "inventory_movement_summary_report.to_date.required", "inventory_movement_summary_report.to_date.required"),

        // Shift Handover V2 Report
        shift_handover_report_company_required("14026", "shift_handover_report.company.required", "shift_handover_report.company.required"),
        shift_handover_report_period_required("14027", "shift_handover_report.period.required", "shift_handover_report.period.required"),
        shift_handover_report_period_invalid("14028", "shift_handover_report.period.invalid", "shift_handover_report.period.invalid"),
        shift_handover_report_paging_invalid("14029", "shift_handover_report.paging.invalid", "shift_handover_report.paging.invalid"),
        shift_handover_report_sort_direction_invalid("14030", "shift_handover_report.sort.direction.invalid", "shift_handover_report.sort.direction.invalid"),

        shift_handover_report_totals_missing("14031", "shift_handover_report.totals.missing", "shift_handover_report.totals.missing"),
        shift_handover_report_query_failed("14032", "shift_handover_report.query.failed", "shift_handover_report.query.failed"),
        shift_handover_report_sql_unavailable("14033", "shift_handover_report.sql.unavailable", "shift_handover_report.sql.unavailable"),

        // Stock Card Report
        stock_card_report_request_required("14023", "stock_card_report.request.required", "stock_card_report.request.required"),
        stock_card_report_from_date_required("14024", "stock_card_report.from_date.required", "stock_card_report.from_date.required"),
        stock_card_report_to_date_required("14025", "stock_card_report.to_date.required", "stock_card_report.to_date.required"),

        ;


        String code;
        String title;
        String msg;

        ValidationCode(String code, String title, String msg) {
            this.code = code;
            this.msg = msg;
            this.title = title;
        }

        ValidationCode(String msg) {
            this.msg = msg;
        }
    }

    /**
     * Chế độ xử lý khi import master data quy cách đóng gói.
     */
    @Getter
    @AllArgsConstructor
    public enum PackagingImportMode {
        CREATE_ONLY("Chỉ tạo mới; code đã tồn tại sẽ báo lỗi"),
        UPDATE_ONLY("Chỉ cập nhật; code chưa tồn tại sẽ báo lỗi"),
        UPSERT("Code đã tồn tại thì cập nhật, chưa tồn tại thì tạo mới");
        private final String description;

        public static PackagingImportMode fromValue(String value) {
            return Arrays.stream(values())
                    .filter(v -> v.name().equalsIgnoreCase(value))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ValidationCode.request_invalid));
        }
    }

    public enum RefTypeLot {
        SOURCE("source"),
        TARGET("target");

        private final String key;

        RefTypeLot(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    /**
     * RefId cau hinh MD GenCode danh rieng cho ma serial he thong.
     */
    @Getter
    public enum SerialGenCodeType {
        SERIAL("SERIAL");

        private final String value;

        SerialGenCodeType(String value) {
            this.value = value;
        }
    }

    @Getter
    @AllArgsConstructor
    public enum SerialState {
        DRAFT("DRAFT"),
        ACTIVE("ACTIVE"),
        REPLACED("REPLACED"),
        CANCELLED("CANCELLED");

        private final String value;
    }

    @Getter
    @AllArgsConstructor
    public enum SerialInventoryState {
        AVAILABLE("AVAILABLE");

        private final String value;
    }

    @Getter
    @AllArgsConstructor
    public enum SerialSourceType {
        SYSTEM("system"),
        SUPPLIER("supplier");

        private final String value;
    }

    public enum ConfigKey {
        COMPANY("COMPANY"),
        SITE("SITE"),
        WAREHOUSE("WAREHOUSE"),
        LOT("LOT");

        private final String key;

        ConfigKey(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    @Getter
    @AllArgsConstructor
    public enum WmsRequestType {
        REQ_GR("REQ-GR", "Yêu cầu Nhập kho"),
        REQ_GI("REQ-GI", "Yêu cầu Xuất kho"),
        REQ_TRANSFER("REQ-TRANSFER", "Yêu cầu Điều chuyển"),
        REQ_ADJ("REQ-ADJ", "Yêu cầu Điều chỉnh"),
        REQ_AUD("REQ-AUD", "Yêu cầu Kiểm kê");

        private final String code;
        private final String name;

        public static WmsRequestType fromCode(String code) {
            if (code == null) return null;
            for (WmsRequestType type : values()) {
                if (type.getCode().equalsIgnoreCase(code)) {
                    return type;
                }
            }
            return null;
        }
    }

    @Getter
    @AllArgsConstructor
    public enum WmsRefType {
        PO("PO"),
        SO("SO"),
        TRANSFER("TRANSFER"),
        AUDIT("AUDIT"),
        PRODUCTION("PRODUCTION"),
        TRANSFER_REQ("TRANSFER_REQ"),
        MANUAL("MANUAL"),
        GR("GR"),
        GI("GI"),
        REQ_GI("REQ-GI"),
        TRN("TRN"),
        ADJ("ADJ");

        private final String code;
    }

    @Getter
    @AllArgsConstructor
    public enum WmsTaskType {
        PUT_AWAY("PUT_AWAY", "TSK-PUT-", "Cất hàng"),
        PICKING("PICKING", "TSK-PICK-", "Lấy hàng"),
        TRANSFER("TRANSFER", "TSK-TRN-", "Điều chuyển nội bộ"),
        AUDIT("AUDIT", "TSK-ADJ-", "Kiểm kê");

        private final String code;
        private final String prefix;
        private final String description;

        public static WmsTaskType fromCode(String code) {
            if (code == null) return null;
            for (WmsTaskType type : values()) {
                if (type.getCode().equalsIgnoreCase(code) || type.name().equalsIgnoreCase(code)) {
                    return type;
                }
            }
            return null;
        }
    }

    @Getter
    @AllArgsConstructor
    public enum WmsTaskState {
        NEW("NEW"),
        IN_PROGRESS("IN_PROGRESS"),
        COMPLETED("COMPLETED"),
        CANCELLED("CANCELLED");

        private final String code;
    }

    /**
     * Trạng thái ledger điều chuyển vật lý, tách khỏi trạng thái workflow của task.
     */
    public enum WmsTransferExecutionState {
        COMPLETED,
        POSTED,
        CANCELLED
    }

    @Getter
    @AllArgsConstructor
    public enum WmsRequestMode {
        DIRECT("DIRECT", 1),
        PO("PO", 2);

        private final String code;
        private final Integer feValue;

        public static WmsRequestMode fromCode(String code) {
            if (code == null || code.isBlank()) return DIRECT;
            for (WmsRequestMode mode : values()) {
                if (mode.code.equalsIgnoreCase(code)
                        || mode.name().equalsIgnoreCase(code)
                        || mode.feValue.toString().equals(code.trim())) {
                    return mode;
                }
            }
            return null;
        }
    }

    @Getter
    @AllArgsConstructor
    @Schema(
            name = "PutAwayCreationMode",
            description = """
                    Chế độ tạo task vận hành kho. Enum này hiện được dùng chung cho các field
                    putAwayCreationMode, pickingCreationMode và transferCreationMode.

                    - AUTO_CREATE: backend tự sinh task khi chứng từ nguồn đã đủ điều kiện nghiệp vụ.
                      Với Put-away, task được sinh từ GR; với Picking, task được sinh sau khi REQ-GI
                      được duyệt; với Transfer, task được sinh khi TRANSFER được release.
                    - MANUAL_CREATE (enum MANUAL): backend không tự sinh task. Người dùng vào màn hình Put-away/Picking,
                      chọn một hoặc nhiều nguồn còn số lượng khả dụng rồi tự tạo task.

                    Chế độ này chỉ quyết định cách tạo task, không quyết định cách tồn vị trí được
                    tăng/giảm khi task được thực hiện.
                    """
    )
    public enum PutAwayCreationMode {
        MANUAL("MANUAL_CREATE"),
        AUTO_CREATE("AUTO_CREATE");

        private final String code;

        public static PutAwayCreationMode fromCode(String code) {
            if (code == null || code.isBlank()) return AUTO_CREATE;
            for (PutAwayCreationMode mode : values()) {
                if (mode.code.equalsIgnoreCase(code)
                        || mode.name().equalsIgnoreCase(code)
                        || (mode == MANUAL && "MANUAL".equalsIgnoreCase(code))) {
                    return mode;
                }
            }
            return null;
        }
    }

    @Getter
    @AllArgsConstructor
    @Schema(
            name = "PickingLocationMode",
            description = """
                    Cách xử lý tồn vật lý theo vị trí khi nhân viên xác nhận lấy hàng.

                    - CONFIRM_ONLY: Picking ghi nhận vị trí/lô/số lượng thực lấy và khóa chống quét
                      trùng, nhưng chưa chuyển hàng sang vị trí staging. Tồn tại vị trí nguồn được
                      giảm theo bước ghi sổ GI.
                    - MOVE_TO_STAGING: ngay khi Picking được xác nhận, hàng được chuyển vật lý từ
                      vị trí nguồn sang vị trí staging/outbound. Khi GI ghi sổ, tồn staging được
                      giảm; nếu GI bị hủy theo luồng hỗ trợ put-back thì hàng được trả về nguồn.

                    Đây là chính sách tồn vị trí, không phải chế độ tự động hay thủ công tạo task.
                    """
    )
    public enum PickingLocationMode {
        CONFIRM_ONLY("CONFIRM_ONLY"),
        MOVE_TO_STAGING("MOVE_TO_STAGING");

        private final String code;

        public static PickingLocationMode fromCode(String code) {
            if (code == null || code.isBlank()) {
                return CONFIRM_ONLY;
            }
            for (PickingLocationMode mode : values()) {
                if (mode.code.equalsIgnoreCase(code) || mode.name().equalsIgnoreCase(code)) {
                    return mode;
                }
            }
            return null;
        }
    }

    @Getter
    @AllArgsConstructor
    @Schema(
            name = "PickingExecutionCodeType",
            description = """
                    Loại mã nhận dạng được quét trong một lần thực hiện Picking và lưu vào bảng audit
                    wms_picking_execution_code.

                    - SERIAL: số serial nhận dạng riêng từng đơn vị sản phẩm.
                    - HANDLING_UNIT: mã đơn vị chứa/xử lý như pallet, thùng, kiện hoặc tote.

                    Backend từ chối mã rỗng, mã trùng trong cùng request và mã đã được sử dụng bởi
                    execution còn hiệu lực. Đây không phải field cấu hình cách tạo Picking.
                    """
    )
    public enum PickingExecutionCodeType {
        SERIAL("SERIAL"),
        HANDLING_UNIT("HANDLING_UNIT");

        private final String code;
    }

    @Getter
    @AllArgsConstructor
    @Schema(
            name = "InventoryRequestSource",
            description = """
                    Nguồn nghiệp vụ của phiếu Inventory GR/GI.

                    - DIRECT: phiếu được tạo trực tiếp hoặc từ tích hợp khác, không claim số lượng từ
                      WMS Request. DIRECT không mặc định đồng nghĩa bỏ qua Put-away/Picking; execution
                      mode của phiếu vẫn được xác định bởi application, dữ liệu tích hợp và chính sách WMS.
                    - WMS_REQUEST: phiếu tham chiếu các dòng REQ-GR/REQ-GI. Backend kiểm tra request
                      planning, số lượng còn lại và quan hệ refId; với outbound, GI nhận/claim phần đã
                      giữ và tham gia lifecycle fulfillment của yêu cầu.

                    Nếu client không truyền giá trị, backend tương thích ngược về DIRECT.
                    """
    )
    public enum InventoryRequestSource {
        DIRECT("DIRECT"),
        WMS_REQUEST("WMS_REQUEST");

        private final String code;

        public static InventoryRequestSource fromCode(String code) {
            if (code == null || code.isBlank()) return DIRECT;
            for (InventoryRequestSource source : values()) {
                if (source.code.equalsIgnoreCase(code) || source.name().equalsIgnoreCase(code)) {
                    return source;
                }
            }
            return null;
        }
    }

    @Getter
    @AllArgsConstructor
    public enum WmsRequestState {
        NEW("NEW"),
        IN_PROGRESS("IN_PROGRESS"),
        COMPLETED("COMPLETED"),
        CLOSED_PARTIAL("CLOSED_PARTIAL"),
        CANCELLED("CANCELLED");

        private final String code;
    }

    public enum WmsFulfillmentState {
        PICKING_PLANNED,
        CLAIMED,
        PICKING,
        PICKED,
        PARTIALLY_ISSUED,
        ISSUED,
        TRANSFERRED,
        CANCELLED,
        RELEASED
    }

    @Getter
    @AllArgsConstructor
    public enum WmsOutboundDecisionState {
        PENDING("PENDING"),
        APPROVED("APPROVED"),
        REJECTED("REJECTED");

        private final String code;
    }

    @Getter
    @AllArgsConstructor
    public enum WmsOverIssuePolicy {
        STRICT("STRICT"),
        ALLOW_WITH_APPROVAL("ALLOW_WITH_APPROVAL");

        private final String code;

        public static WmsOverIssuePolicy fromCode(String code) {
            if (code == null || code.isBlank()) {
                return STRICT;
            }

            for (WmsOverIssuePolicy policy : values()) {
                if (policy.code.equalsIgnoreCase(code)
                        || policy.name().equalsIgnoreCase(code)) {
                    return policy;
                }
            }
            return null;
        }
    }

}
