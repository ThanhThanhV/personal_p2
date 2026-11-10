package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Đầu phiếu nhập/xuất/điều chỉnh/điều chuyển. Trước lưu, import và gửi duyệt phải có cấu hình "
        + "quản lý giá COMPANY hoặc SITE phù hợp với toàn bộ tồn giá của công ty; thiếu hoặc đổi cấp sẽ bị chặn.")
// Phieu nhap/xuat/transfer/adjust kho
public class InvHeaderDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Khóa đầu phiếu nguồn để liên kết lỗi import; không thay cho ID DB được sinh khi nhập.")
    Long checkId;

    @Schema(description = "Ứng dụng nguồn")
    String application;

    @Schema(description = "Loại tham chiếu")
    String refType;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Trường tương thích cấu trúc cũ, không dùng để chọn nguồn điều chỉnh kiểm kê. Với type=AUDIT, truyền refType=AUDIT, refHeaderCode và refId trên từng dòng item.transactions; không truyền auditId/refCode ở header.", deprecated = true)
    Long auditId;

    @Schema(description = "Tham chiếu liên quan")
    String relatedRef;

    @Schema(description = "Id lệnh sản xuất (mrp-service) đã sinh ra phiếu này - chỉ có ở phiếu GR-PROD (nhập kho "
            + "thành phẩm/BTP từ sản xuất)")
    @Deprecated(since = "2026-09", forRemoval = true)
    Long productionOrderId;

    @Schema(description = "Mã lệnh sản xuất (mrp-service) đã sinh ra phiếu này - chỉ có ở phiếu GR-PROD (nhập kho "
            + "thành phẩm/BTP từ sản xuất)")
    @Deprecated(since = "2026-09", forRemoval = true)
    String productionOrderCode;

    // Ma giao dich
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    // Loai giao dich lay tu MD transactionType lay truong Code
    @Schema(description = "Mã loại giao dịch")
    String transCode;

    // Loai giao dich lay tu MD transactionType lay truong Type
    @Schema(description = "Loại giao dịch")
    String transType;

    @Schema(description = "Mã nghiệp vụ giao dịch")
    String transaction;

    // Loai: IN/OUT/TRANSFER
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(
            description = """
                    Nguồn nghiệp vụ của phiếu Inventory.
                    DIRECT: không claim dòng từ WMS Request; phiếu vẫn có thể phải Put-away/Picking
                    nếu execution policy xác định LOCAL_WMS.
                    WMS_REQUEST: phiếu tham chiếu REQ-GR/REQ-GI, backend kiểm tra refId, số lượng còn
                    lại và cập nhật lifecycle requested/claimed/issued.
                    """,
            allowableValues = {"DIRECT", "WMS_REQUEST"},
            defaultValue = "DIRECT",
            example = "WMS_REQUEST"
    )
    String requestSourceType;

    // Ky hach toan
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

    // Ngay giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    // Loai tien te
    @Schema(description = "Loại tiền tệ (VND, USD...)")
    String currency;

    // Ty gia
    @Schema(description = "Tỷ giá hối đoái")
    BigDecimal exchangeRate;

    // Loai ty gia
    @Schema(description = "Loại tỷ giá")
    String exchangeType;

    // Ngay hieu luc ty gia
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hiệu lực tỷ giá")
    Instant exchangeEffectDate;

    // So hoa don
    @Schema(description = "Số hóa đơn")
    String invoiceNo;

    @Schema(description = "Bill ID từ POS")
    String billId;

    // So chung tu
    @Schema(description = "Số chứng từ")
    String documentNo;

    // Ngay chung tu
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày chứng từ")
    Instant documentDate;

    // Tong gia von hang hoa
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    // Ngay het han giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hết hạn giao dịch")
    Instant expiredDate;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Builder.Default
    @Schema(description = "Tự động đồng bộ tính toán kho")
    Boolean syncAuto = true;

    @Builder.Default
    @Schema(description = "Tự động tìm và ánh xạ lô phù hợp ở kho đích khi điều chuyển (TRANSFER)")
    Boolean autoFindTargetLot = false;

    // Nguoi phu trach
    @Schema(description = "ID người chịu trách nhiệm")
    String responsibleId;

    @Schema(description = "ID nhà cung cấp (MDM)")
    Long vendorId;

    @Schema(description = "ID khách hàng (MDM)")
    Long customerId;

    // Co the huy chung tu
    @Builder.Default
    // @JsonProperty("isCancelable")
    @Schema(description = "Trạng thái có thể hủy chứng từ hay không")
    Boolean cancelable = false;

    // Da huy chung tu
    @Schema(description = "Đã hủy chứng từ hay không")
    Boolean canceled;

    @Schema(description = "Dữ liệu bổ sung dạng Map JSON")
    Map<String, Object> data;

    @Builder.Default
    @Schema(description = "Cấu hình quy trình phê duyệt")
    Map<String, Object> workflowConfig = new HashMap<>();

    // Danh sach du lieu giao dich
    @Schema(description = "Dòng chi tiết dùng cho import/sync và kết quả chứng từ. Trong cùng đầu phiếu, "
            + "hàng/site/kho/vị trí không được trùng; location trống/0 là cấp kho, tách khỏi từng vị trí. "
            + "API tạo/sửa V2 nhận các dòng đầu vào tại item.transactions.")
    List<InvTransactionDTO> transactions;

    @Builder.Default
    @Schema(description = "Danh sách serial gửi kèm chứng từ. GR/ADJ-IN supplier có thể import mã mới hoặc gán mã đã có trong cùng lần lưu; item system được backend tự sinh. GI/ADJ-OUT/TRANSFER dùng danh sách để chọn đích danh serial; TRANSFER kiểm tra theo bucket SOURCE")
    List<SerialDTO> serials = new ArrayList<>();

    // Danh sach du lieu giao dich lo
    @Builder.Default
    @Schema(description = "Phân bổ lô của chứng từ. Một dòng hàng có thể phân bổ nhiều lô; không dùng nhiều dòng hàng "
            + "cùng bucket để thay cho phân bổ. TRANSFER V2 nhận item.transactions, không nhận payload lô legacy.")
    List<LotTransactionDTO> lotTransactions = new ArrayList<>();

    @Schema(description = "Yêu cầu cập nhật rõ ràng cấu hình HSD mới nhất cho mọi dòng GR nháp khi bị lỗi lệch phiên "
            + "bản (7601). Chỉ áp dụng lúc lưu nháp; PENDING giữ snapshot đã gửi duyệt.", example = "false", nullable = true)
    Boolean refreshExpiryPolicy;

    public Instant getTransDate() {
        return ObjectUtils.isEmpty(transDate)
                ? Instant.now()
                : transDate;
    }

    /**
     * Trả đúng giá trị client truyền để các biên import/validation phân biệt
     * được ngày giao dịch bị thiếu với fallback hiện hữu của getTransDate().
     */
    @JsonIgnore
    public Instant getNullableTransDate() {
        return transDate;
    }

    public void buildConfigWorkflow() {
        if (workflowConfig == null) {
            workflowConfig = new HashMap<>();
        }
        workflowConfig.put("refApp", "scm-inv-service");
        workflowConfig.put("refEntity", "inv_header");
        workflowConfig.put("refType", ApplicationConstants.WorkflowRootType.resolveFromTransType(transType, transaction));
        workflowConfig.put("refId", getId());
    }

    public InvHeaderDTO(Long id, String code, String type, String refCode, String refType, String application,
                        String transCode, String transType, Instant transDate, String transaction, String period,
                        String currency, BigDecimal exchangeRate, String exchangeType, Instant exchangeEffectDate, String invoiceNo,
                        String documentNo, Instant documentDate, BigDecimal totalAmount, Instant expiredDate, String description,
                        Map<String, Object> data,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status, Boolean cancelable,
                        String requestSourceType, Long productionOrderId, String productionOrderCode
    ) {
        this(id, code, type, refCode, refType, application, transCode, transType, transDate, transaction, period,
                currency, exchangeRate, exchangeType, exchangeEffectDate, invoiceNo, documentNo, documentDate, totalAmount,
                expiredDate, description, data, companyId, createDate, createBy, modifiedDate, updateBy, version, status,
                cancelable, requestSourceType, productionOrderId, productionOrderCode, null, null);
    }

    public InvHeaderDTO(Long id, String code, String type, String refCode, String refType, String application,
                        String transCode, String transType, Instant transDate, String transaction, String period,
                        String currency, BigDecimal exchangeRate, String exchangeType, Instant exchangeEffectDate, String invoiceNo,
                        String documentNo, Instant documentDate, BigDecimal totalAmount, Instant expiredDate, String description,
                        Map<String, Object> data,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status, Boolean cancelable,
                        String requestSourceType, Long productionOrderId, String productionOrderCode, Long vendorId
    ) {
        this(id, code, type, refCode, refType, application, transCode, transType, transDate, transaction, period,
                currency, exchangeRate, exchangeType, exchangeEffectDate, invoiceNo, documentNo, documentDate, totalAmount,
                expiredDate, description, data, companyId, createDate, createBy, modifiedDate, updateBy, version, status,
                cancelable, requestSourceType, productionOrderId, productionOrderCode, vendorId, null);
    }

    public InvHeaderDTO(Long id, String code, String type, String refCode, String refType, String application,
                        String transCode, String transType, Instant transDate, String transaction, String period,
                        String currency, BigDecimal exchangeRate, String exchangeType, Instant exchangeEffectDate, String invoiceNo,
                        String documentNo, Instant documentDate, BigDecimal totalAmount, Instant expiredDate, String description,
                        Map<String, Object> data,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status, Boolean cancelable,
                        String requestSourceType, Long productionOrderId, String productionOrderCode, Long vendorId, Long customerId
    ) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refCode = refCode;
        this.refType = refType;
        this.application = application;
        this.transCode = transCode;
        this.transType = transType;
        this.transDate = transDate;
        this.transaction = transaction;
        this.period = period;
        this.currency = currency;
        this.exchangeRate = exchangeRate;
        this.exchangeType = exchangeType;
        this.exchangeEffectDate = exchangeEffectDate;
        this.invoiceNo = invoiceNo;
        this.documentNo = documentNo;
        this.documentDate = documentDate;
        this.totalAmount = totalAmount;
        this.expiredDate = expiredDate;
        this.description = description;
        this.data = data;
        this.cancelable = cancelable;
        this.requestSourceType = requestSourceType != null
                ? requestSourceType
                : ApplicationConstants.InventoryRequestSource.DIRECT.getCode();
        this.productionOrderId = productionOrderId;
        this.productionOrderCode = productionOrderCode;
        this.vendorId = vendorId;
        this.customerId = customerId;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public void init(RequestContext context) {
        Instant now = context.getRequestTime();

        //this.setId(SnowflakeId.getInstance().nextId());

        // Audit
        this.setCreateDate(now);
        this.setCreateBy(context.getRequester());
        this.setModifiedDate(now);
        this.setUpdateBy(context.getRequester());
        this.setStatus(ApplicationConstants.STATUS_NEW);
        this.setNew(true);
    }

}
