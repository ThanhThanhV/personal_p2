package com.xdp.inv.wms.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Phân loại cách thực thi một phiếu xuất kho trước khi WMS can thiệp.
 *
 * <p>GI là chứng từ tồn kho dùng chung cho nhiều nguồn như INV, PO, SO, POS và hệ thống ngoài.
 * Vì vậy không được suy luận rằng cứ bật Layer 2 thì mọi GI đều phải có task PICKING.</p>
 */
@Service
public class WmsGiExecutionPolicyService {

    public static final String EXECUTION_MODE_KEY = "wmsExecutionMode";

    public enum ExecutionMode {
        LOCAL_WMS,
        EXTERNAL_WMS,
        DIRECT,
        REVERSAL
    }

    private final WmsConfigService wmsConfigService;

    public WmsGiExecutionPolicyService(WmsConfigService wmsConfigService) {
        this.wmsConfigService = wmsConfigService;
    }

    public boolean requiresLocalPicking(RequestContext context, InvHeader header) {
        TenantWmsConfig config = header != null
                && (hasSnapshot(header.getData()) || header.getDocumentDate() != null)
                ? wmsConfigService.getWmsConfig(context, header.getData(), header.getDocumentDate())
                : wmsConfigService.getWmsConfig(context);

        return config != null
                && config.isEnableWarehouseLogistics()
                && resolve(header) == ExecutionMode.LOCAL_WMS;
    }

    public boolean requiresLocalPicking(RequestContext context, InvHeaderDTO header) {
        TenantWmsConfig config = header != null
                && (hasSnapshot(header.getData()) || header.getDocumentDate() != null)
                ? wmsConfigService.getWmsConfig(context, header.getData(), header.getDocumentDate())
                : wmsConfigService.getWmsConfig(context);

        return config != null
                && config.isEnableWarehouseLogistics()
                && resolve(header) == ExecutionMode.LOCAL_WMS;
    }

    private boolean hasSnapshot(Map<String, Object> data) {
        return data != null && data.containsKey(WmsConfigService.SNAPSHOT_KEY);
    }

    /**
     * Xác định mode và giữ tương thích ngược:
     *
     * <ul>
     *     <li>Phiếu đảo luôn là REVERSAL.</li>
     *     <li>GI từ REQ-GI luôn do WMS nội bộ thực thi.</li>
     *     <li>Nguồn tích hợp có thể chỉ định rõ mode trong {@code data.wmsExecutionMode}
     *         khi GI không thuộc REQ-GI.</li>
     *     <li>GI trực tiếp do scm-inv-service tạo giữ luồng Inventory Core mặc định;
     *         chỉ khi chứng từ có mode WMS explicit mới chuyển sang WMS nội bộ.</li>
     *     <li>PO/SO/POS và hệ thống ngoài mặc định giữ luồng DIRECT cũ.</li>
     * </ul>
     */
    public ExecutionMode resolve(InvHeader header) {
        if (!isGoodsIssue(header)) {
            return ExecutionMode.DIRECT;
        }

        if (isReversal(header)) {
            return ExecutionMode.REVERSAL;
        }

        ExecutionMode explicitMode = resolveExplicitMode(header.getData());

        // GI từ REQ-GI phải được lấy hàng trước khi ghi sổ. Mode DIRECT hoặc
        // EXTERNAL_WMS mâu thuẫn với nguồn này nên không được bỏ qua Picking.
        if (header.isWmsRequestSource()) {
            if (explicitMode != null && explicitMode != ExecutionMode.LOCAL_WMS) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            return ExecutionMode.LOCAL_WMS;
        }

        if (explicitMode != null) {
            return explicitMode;
        }

        return ExecutionMode.DIRECT;
    }

    public ExecutionMode resolve(InvHeaderDTO header) {
        if (header == null
                || !ApplicationConstants.TransactionType.GI.getValue()
                .equalsIgnoreCase(header.getTransaction())) {
            return ExecutionMode.DIRECT;
        }

        if (ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equalsIgnoreCase(Objects.toString(header.getRefType(), ""))) {
            return ExecutionMode.REVERSAL;
        }

        ExecutionMode explicitMode = resolveExplicitMode(header.getData());

        // DTO khi duyệt phải tuân cùng ràng buộc với entity lúc gửi duyệt.
        if (ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equalsIgnoreCase(Objects.toString(header.getRequestSourceType(), ""))) {
            if (explicitMode != null && explicitMode != ExecutionMode.LOCAL_WMS) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            return ExecutionMode.LOCAL_WMS;
        }

        if (explicitMode != null) {
            return explicitMode;
        }

        return ExecutionMode.DIRECT;
    }

    private boolean isGoodsIssue(InvHeader header) {
        return header != null
                && ApplicationConstants.TransactionType.GI.getValue()
                .equalsIgnoreCase(header.getTransaction());
    }

    private boolean isReversal(InvHeader header) {
        return ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equalsIgnoreCase(Objects.toString(header.getRefType(), ""));
    }

    private ExecutionMode resolveExplicitMode(Map<String, Object> data) {
        if (data == null) {
            return null;
        }

        Object rawMode = data.get(EXECUTION_MODE_KEY);

        if (rawMode == null) {
            return null;
        }

        try {
            ExecutionMode mode = ExecutionMode.valueOf(
                    rawMode.toString().trim().toUpperCase(Locale.ROOT)
            );

            if (mode == ExecutionMode.REVERSAL) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.invalid_request
                );
            }

            return mode;
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.invalid_request
            );
        }
    }
}
