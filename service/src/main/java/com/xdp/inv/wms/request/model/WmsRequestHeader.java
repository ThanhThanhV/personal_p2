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
 * Entity đại diện cho Header của Yêu cầu Kho WMS (Layer 3 - Request Planning Layer).
 * Áp dụng cho các loại: REQ-GR, REQ-GI, REQ-TRANSFER, REQ-ADJ.
 */
/**
 * Bảng đầu phiếu yêu cầu kho WMS.
 *
 * <p>Lưu thông tin chung của REQ-GR, REQ-GI, REQ-TRANSFER và REQ-ADJ. Đây là lớp
 * kế hoạch/phê duyệt nhu cầu; bản thân bảng không làm tăng hoặc giảm tồn kho.</p>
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

    @Column(nullable = false, length = 50, unique = true)
    String code;

    @Column(nullable = false, length = 20)
    String type;

    @Column(length = 20)
    String mode;

    @Column(name = "cate_request_id")
    Long cateRequestId;

    @Column(name = "org_id")
    Long orgId;

    @Column(name = "supplier", length = 50)
    String supplier;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expectedDate;

    @Column(columnDefinition = "TEXT")
    String description;

    @Column(nullable = false, length = 20, columnDefinition = "varchar(20) default 'NEW'")
    @Builder.Default
    String state = ApplicationConstants.WmsRequestState.NEW.getCode();

    @Column(columnDefinition = "TEXT")
    String closeReason;

    @Column(length = 50)
    String closeReasonCode;

    String closedBy;

    Instant closedAt;

    @Column(name = "wms_config_version", length = 100)
    String wmsConfigVersion;

    @Column(name = "wms_config_data", columnDefinition = "TEXT")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> wmsConfigData;

    Long requesterId;

    Instant requestingDate;

    /**
     * Loại chứng từ nguồn ở service khác tạo ra yêu cầu (vd MAINTENANCE_ORDER).
     */
    @Column(name = "ref_type", length = 50)
    String refType;

    /**
     * ID chứng từ nguồn (vd id lệnh bảo trì).
     */
    @Column(name = "ref_id")
    Long refId;

    /**
     * Đóng phần yêu cầu xuất còn lại sau khi đã giải phóng lượng giữ chưa được GI nhận.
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
