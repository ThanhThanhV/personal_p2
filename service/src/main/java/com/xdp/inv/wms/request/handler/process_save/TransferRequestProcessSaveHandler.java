package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

/**
 * Kiểm tra dữ liệu khi lưu yêu cầu điều chuyển REQ-TRANSFER.
 *
 * <p>Mỗi dòng là một cặp nguyên tử nguồn -> đích. Không tách thành hai dòng
 * và không ghép các dòng theo vật tư.</p>
 */
@Component
public class TransferRequestProcessSaveHandler extends AbstractWmsRequestProcessSaveHandler {

    @Override
    public boolean supports(String requestType) {
        return ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode()
                .equalsIgnoreCase(requestType);
    }

    @Override
    public void preProcess(
            RequestContext context,
            WmsRequestHeaderDTO header,
            List<WmsRequestLineDTO> lines
    ) {
        for (WmsRequestLineDTO line : lines) {
            boolean clientChangedExecution = line.getExecutedQuantity() != null
                    && Math.abs(line.getExecutedQuantity())
                    >= ApplicationConstants.EPSILON.doubleValue();

            if (clientChangedExecution) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_transfer_request_validate_executed_quantity
                );
            }
        }
    }

    @Override
    protected void validateLineCustom(
            RequestContext context,
            WmsRequestHeaderDTO header,
            WmsRequestLineDTO line,
            WmsReference reference,
            Long lineId,
            Map<Long, List<InfoMessageDTO>> messages,
            boolean showError
    ) {
        boolean hasSource = hasReference(line.getSiteId(), line.getSiteCode())
                && hasReference(line.getWarehouseId(), line.getWarehouseCode());
        boolean hasTarget = hasReference(line.getToSiteId(), line.getToSiteCode())
                && hasReference(line.getToWarehouseId(), line.getToWarehouseCode());

        if (!hasSource) {
            addError(
                    messages,
                    lineId,
                    "warehouseCode",
                    ApplicationConstants.ValidationCode.wms_transfer_request_validate_required_source
            );
        }
        if (!hasTarget) {
            addError(
                    messages,
                    lineId,
                    "toWarehouseCode",
                    ApplicationConstants.ValidationCode.wms_transfer_request_validate_required_target
            );
        }

        boolean sourceHasLocation = hasReference(line.getLocationId(), line.getLocationCode());
        boolean targetHasLocation = hasReference(line.getToLocationId(), line.getToLocationCode());
        if (sourceHasLocation != targetHasLocation) {
            addError(
                    messages,
                    lineId,
                    "toLocationCode",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_location_mismatch
            );
        }

        if (hasSource
                && hasTarget
                && sourceHasLocation == targetHasLocation
                && sameStorage(line, reference, sourceHasLocation, targetHasLocation)) {
            addError(
                    messages,
                    lineId,
                    "toWarehouseCode",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_same_storage
            );
        }

        ItemDTO item = line.getItemId() != null
                ? reference.getItemMap().get(line.getItemId())
                : reference.getItemCodeMap().get(line.getItemCode());
        boolean lotSelected = line.getLotId() != null
                || StringUtils.isNotBlank(line.getLotCode());
        // Request có thể giữ bucket nguồn; TRANSFER V2 mới chốt lot thực tế.
        // Item không quản lý lot không được gắn một lot đích danh giả.
        if (!lotSelected) {
            return;
        }
        if (item != null && !Boolean.TRUE.equals(item.getLotManaged())) {
            addError(messages, lineId, "lotCode",
                    ApplicationConstants.ValidationCode.wms_transfer_request_validate_source_lot_scope);
            return;
        }
        LotMaster sourceLot = resolveSourceLot(line, reference);
        if (sourceLot == null) {
            addError(
                    messages,
                    lineId,
                    "lotCode",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found
            );
            return;
        }

        if (!matchesSourceScope(line, sourceLot, reference)) {
            addError(
                    messages,
                    lineId,
                    "lotCode",
                    ApplicationConstants.ValidationCode.wms_transfer_request_validate_source_lot_scope
            );
        }
    }

    @Override
    public void postProcess(
            RequestContext context,
            WmsRequestHeader header,
            List<WmsRequestLine> lines
    ) {
        // Reservation được tạo lúc gửi duyệt, không tạo khi lưu nháp.
    }

    private LotMaster resolveSourceLot(WmsRequestLineDTO line, WmsReference reference) {
        if (line.getLotId() != null) {
            return reference.getLotMap().get(line.getLotId());
        }
        if (StringUtils.isNotBlank(line.getLotCode())) {
            return reference.getLotCodeMap().get(line.getLotCode());
        }
        return null;
    }

    private boolean matchesSourceScope(
            WmsRequestLineDTO line,
            LotMaster lot,
            WmsReference reference
    ) {
        ItemDTO item = line.getItemId() != null
                ? reference.getItemMap().get(line.getItemId())
                : StringUtils.isNotBlank(line.getItemCode())
                ? reference.getItemCodeMap().get(line.getItemCode())
                : null;
        SiteDTO site = line.getSiteId() != null
                ? reference.getSiteMap().get(line.getSiteId())
                : StringUtils.isNotBlank(line.getSiteCode())
                ? reference.getSiteCodeMap().get(line.getSiteCode())
                : null;
        WarehouseDTO warehouse = line.getWarehouseId() != null
                ? reference.getWarehouseMap().get(line.getWarehouseId())
                : StringUtils.isNotBlank(line.getWarehouseCode())
                ? reference.getWarehouseCodeMap().get(line.getWarehouseCode())
                : null;
        WarehouseLocation location = line.getLocationId() != null
                ? reference.getLocationMap().get(line.getLocationId())
                : StringUtils.isNotBlank(line.getLocationCode())
                ? reference.getLocationCodeMap().get(line.getLocationCode())
                : null;

        Long locationId = location != null ? location.getId() : null;
        return item != null
                && site != null
                && warehouse != null
                && Objects.equals(item.getId(), lot.getItemId())
                && Objects.equals(site.getId(), lot.getSiteId())
                && Objects.equals(warehouse.getId(), lot.getWarehouseId())
                && Objects.equals(locationId, lot.getLocationId());
    }

    private boolean sameStorage(
            WmsRequestLineDTO line,
            WmsReference reference,
            boolean sourceHasLocation,
            boolean targetHasLocation
    ) {
        Long sourceSiteId = resolveSiteId(line.getSiteId(), line.getSiteCode(), reference);
        Long targetSiteId = resolveSiteId(line.getToSiteId(), line.getToSiteCode(), reference);
        Long sourceWarehouseId = resolveWarehouseId(
                line.getWarehouseId(), line.getWarehouseCode(), reference
        );
        Long targetWarehouseId = resolveWarehouseId(
                line.getToWarehouseId(), line.getToWarehouseCode(), reference
        );
        Long sourceLocationId = resolveLocationId(
                line.getLocationId(), line.getLocationCode(), reference
        );
        Long targetLocationId = resolveLocationId(
                line.getToLocationId(), line.getToLocationCode(), reference
        );

        boolean sameLocation = !sourceHasLocation && !targetHasLocation
                || Objects.equals(sourceLocationId, targetLocationId);

        return Objects.equals(sourceSiteId, targetSiteId)
                && Objects.equals(sourceWarehouseId, targetWarehouseId)
                && sameLocation;
    }

    private Long resolveSiteId(Long id, String code, WmsReference reference) {
        SiteDTO value = id != null
                ? reference.getSiteMap().get(id)
                : StringUtils.isNotBlank(code) ? reference.getSiteCodeMap().get(code) : null;
        return value != null ? value.getId() : null;
    }

    private Long resolveWarehouseId(Long id, String code, WmsReference reference) {
        WarehouseDTO value = id != null
                ? reference.getWarehouseMap().get(id)
                : StringUtils.isNotBlank(code) ? reference.getWarehouseCodeMap().get(code) : null;
        return value != null ? value.getId() : null;
    }

    private Long resolveLocationId(Long id, String code, WmsReference reference) {
        WarehouseLocation value = id != null
                ? reference.getLocationMap().get(id)
                : StringUtils.isNotBlank(code) ? reference.getLocationCodeMap().get(code) : null;
        return value != null ? value.getId() : null;
    }

    private boolean hasReference(Long id, String code) {
        return id != null || StringUtils.isNotBlank(code);
    }

    private void addError(
            Map<Long, List<InfoMessageDTO>> messages,
            Long lineId,
            String field,
            ApplicationConstants.ValidationCode code
    ) {
        handleInfoMessages(true, messages, lineId, field, code);
    }
}
