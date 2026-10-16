package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Map;

/**
 * Đầu phiếu nhu cầu kho, lưu tại bảng {@code wms_request_header}.
 *
 * <p>Thuộc tầng Request Planning: khai báo nhu cầu, gửi duyệt và theo dõi tiến độ.
 * Chi tiết hàng/số lượng nằm tại {@link WmsRequestLine}; task là kế hoạch vận hành,
 * còn GR/GI/TRANSFER mới là chứng từ ghi sổ tồn chính thức.</p>
 *
 * <ul>
 *     <li>REQ-GR: GR ghi sổ cập nhật lượng đã nhận; PUT_AWAY cất hàng sau đó.</li>
 *     <li>REQ-GI: lưu kiểm tra tồn, gửi duyệt giữ tồn qua allocation; Picking
 *     ghi nhận lô thực lấy, GI nhận phần giữ và ghi sổ xuất.</li>
 *     <li>REQ-TRANSFER: giữ tồn nguồn; chứng từ TRANSFER nhận phần giữ, task
 *     thực hiện di chuyển và Core ghi sổ hai vế nguồn/đích.</li>
 * </ul>
 *
 * <p>{@code status} kế thừa là trạng thái workflow; {@code state} là tiến độ
 * nghiệp vụ, không được dùng thay nhau. Các liên kết ID phải tra trong cùng
 * {@code companyId}; mã chứng từ chỉ bổ sung thông tin hiển thị/truy vết.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_request_header", indexes = {
        @Index(name = "idx_wms_req_hdr_company", columnList = "companyId"),
        @Index(name = "idx_wms_req_hdr_code", columnList = "companyId, code"),
        @Index(name = "idx_wms_req_hdr_ref", columnList = "companyId, refType, refId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestHeader extends PersistableEntity<Long> {

    @Id
    Long id;

    /** Mã được chuẩn hóa chữ hoa và kiểm tra quy tắc mã trước khi lưu. */
    @Column(nullable = false, length = 50, unique = true)
    String code;

    /** Loại nhu cầu theo WmsRequestType, ví dụ REQ-GR, REQ-GI, REQ-TRANSFER. */
    @Column(nullable = false, length = 20)
    String type;

    /** Chế độ nguồn yêu cầu: DIRECT hoặc PO; không phải chế độ di chuyển Picking. */
    @Column(length = 20)
    String mode;

    /** Danh mục yêu cầu để xác định cấu hình workflow. */
    @Column(name = "cate_request_id")
    Long cateRequestId;

    /** Bộ phận của nhu cầu, có thể được mang sang task sinh từ yêu cầu. */
    @Column(name = "org_id")
    Long orgId;

    @Column(name = "supplier", length = 50)
    String supplier;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expectedDate;

    @Column(columnDefinition = "TEXT")
    String description;

    /** NEW, IN_PROGRESS, COMPLETED, CLOSED_PARTIAL hoặc CANCELLED theo tiến độ. */
    @Column(nullable = false, length = 20, columnDefinition = "varchar(20) default 'NEW'")
    @Builder.Default
    String state = ApplicationConstants.WmsRequestState.NEW.getCode();

    /** Lý do đóng phần nhu cầu còn lại; giữ nguyên lịch sử phần đã thực hiện. */
    @Column(columnDefinition = "TEXT")
    String closeReason;

    /** Mã lý do đóng theo danh mục, tách khỏi nội dung giải trình tự do. */
    @Column(length = 50)
    String closeReasonCode;

    /** Người và thời điểm đóng phần còn lại của yêu cầu. */
    String closedBy;

    Instant closedAt;

    /** Phiên bản cấu hình WMS tương ứng với snapshot đã chốt cho yêu cầu. */
    @Column(name = "wms_config_version", length = 100)
    String wmsConfigVersion;

    /**
     * Map chứa wmsConfigSnapshot/wmsConfigVersion, được chốt khi lưu yêu cầu.
     * Service dùng snapshot để xử lý tiếp theo đúng chính sách của phiếu.
     */
    @Column(name = "wms_config_data", columnDefinition = "TEXT")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> wmsConfigData;

    Long requesterId;

    Instant requestingDate;

    /**
     * Loại chứng từ tạo nhu cầu, ví dụ MAINTENANCE_ORDER; không phải loại task.
     */
    @Column(name = "ref_type", length = 50)
    String refType;

    /**
     * ID chứng từ nguồn đi cùng refType; khác ID GR/GI thực hiện yêu cầu.
     */
    @Column(name = "ref_id")
    Long refId;

    /**
     * Ghi trạng thái và audit đóng phần xuất còn lại sau khi service đã giải phóng
     * phần giữ chưa được GI nhận. Method này không tự giải phóng allocation.
     */
    public void closeRemaining(
            RequestContext context,
            boolean fullyIssued,
            String reason
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        this.state = fullyIssued
                ? ApplicationConstants.WmsRequestState.COMPLETED.getCode()
                : ApplicationConstants.WmsRequestState.CLOSED_PARTIAL.getCode();
        this.closeReason = reason.trim();
        this.closedBy = requester;
        this.closedAt = now;
        this.setUpdateBy(requester);
        this.setModifiedDate(now);
    }

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static WmsRequestHeader of(RequestContext context, String code, String type) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsRequestHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(WmsDocumentCodeValidator.normalize(code))
                .type(type)
                .mode(ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(type)
                        ? ApplicationConstants.WmsRequestMode.DIRECT.getCode() : null)
                .status(ApplicationConstants.STATUS_NEW)
                .state(ApplicationConstants.WmsRequestState.NEW.getCode())
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                //.version(0L)
                .isNew(true)
                .build();
    }

    public static WmsRequestHeader of(RequestContext context, WmsRequestHeaderDTO dto) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsRequestHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(WmsDocumentCodeValidator.normalize(dto.getCode()))
                .type(dto.getType())
                .mode(dto.getMode())
                .orgId(dto.getOrgId())
                .supplier(dto.getSupplier())
                .expectedDate(dto.getExpectedDate())
                .description(dto.getDescription())
                .cateRequestId(dto.getCateRequestId())
                .status(ApplicationConstants.STATUS_NEW)
                .state(ApplicationConstants.WmsRequestState.NEW.getCode())
                .requesterId(dto.getRequesterId())
                .requestingDate(dto.getRequestingDate())
                .refType(dto.getRefType())
                .refId(dto.getRefId())
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                //.version(0L)
                .isNew(true)
                .build();
    }

    public void updateFromDTO(RequestContext context, WmsRequestHeaderDTO dto) {
        if (dto == null) return;
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (dto.getType() != null) this.type = dto.getType();
        if (dto.getMode() != null) this.mode = dto.getMode();
        if (dto.getSupplier() != null) this.supplier = dto.getSupplier();
        if (dto.getDescription() != null) this.description = dto.getDescription();
        if (dto.getExpectedDate() != null) this.expectedDate = dto.getExpectedDate();
        if (dto.getCateRequestId() != null) this.cateRequestId = dto.getCateRequestId();
        if (dto.getOrgId() != null) this.orgId = dto.getOrgId();
        if (dto.getRequesterId() != null) this.requesterId = dto.getRequesterId();
        if (dto.getRequestingDate() != null) this.requestingDate = dto.getRequestingDate();
        if (dto.getRefType() != null) this.refType = dto.getRefType();
        if (dto.getRefId() != null) this.refId = dto.getRefId();
        this.setUpdateBy(updater);
        this.setModifiedDate(now);
    }

    public WmsRequestHeaderDTO toDTO() {
        return toDTO(null);
    }

    public WmsRequestHeaderDTO toDTO(String cateRequestCode) {
        WmsRequestHeaderDTO dto = WmsRequestHeaderDTO.builder()
                .id(this.getId())
                .code(this.getCode())
                .type(this.getType())
                .mode(this.getMode())
                .state(this.getState())
                .orgId(this.getOrgId())
                .supplier(this.getSupplier())
                .expectedDate(this.getExpectedDate())
                .description(this.getDescription())
                .closeReason(this.getCloseReason())
                .closeReasonCode(this.getCloseReasonCode())
                .closedBy(this.getClosedBy())
                .closedAt(this.getClosedAt())
                .wmsConfigVersion(this.getWmsConfigVersion())
                .status(this.getStatus())
                .cateRequestId(this.getCateRequestId())
                .cateRequestCode(cateRequestCode)
                .refType(this.getRefType())
                .refId(this.getRefId())
                .createBy(this.getCreateBy())
                .updateBy(this.getUpdateBy())
                .createDate(this.getCreateDate())
                .modifiedDate(this.getModifiedDate())
                .build();
        dto.buildConfigWorkflow();
        return dto;
    }
}
