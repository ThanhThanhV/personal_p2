package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class OutboundRequestProcessSaveHandler extends AbstractWmsRequestProcessSaveHandler {

    private final SharedPrdMatIssueAPI prdMatIssueAPI;

    @Override
    public boolean supports(String requestType) {
        return ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(requestType);
    }

    @Override
    public void preProcess(
            RequestContext context,
            WmsRequestHeaderDTO header,
            List<WmsRequestLineDTO> lines
    ) {
        for (WmsRequestLineDTO line : lines) {
            boolean hasClientExecutedQuantity = line.getId() == null
                    && line.getExecutedQuantity() != null
                    && Math.abs(line.getExecutedQuantity())
                    >= ApplicationConstants.EPSILON.doubleValue();
            if (hasClientExecutedQuantity) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
        }
        validateProductionMaterialLines(context, lines);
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
        // Base validation covers item, UOM, site, warehouse and optional location.
    }

    @Override
    public void postProcess(
            RequestContext context,
            WmsRequestHeader header,
            List<WmsRequestLine> lines
    ) {
        // No outbound side effect is allowed before submit.
    }

    private void validateProductionMaterialLines(
            RequestContext context,
            List<WmsRequestLineDTO> lines
    ) {
        Set<Long> prdOrdIds = new LinkedHashSet<>();
        for (WmsRequestLineDTO line : lines) {
            boolean hasId = line.getPrdOrdId() != null;
            boolean hasCode = line.getPrdOrdCode() != null
                    && !line.getPrdOrdCode().isBlank();
            if (hasId != hasCode) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            if (hasId) {
                prdOrdIds.add(line.getPrdOrdId());
            }
        }
        if (prdOrdIds.isEmpty()) {
            return;
        }

        List<PrdOrdMatReqDTO> requirements = prdMatIssueAPI.calculateMatReqs(
                context,
                PrdOrdMatReq.builder()
                        .productionOrderIds(List.copyOf(prdOrdIds))
                        .build()
        );
        Map<Long, PrdOrdMatReqDTO> requirementByOrder = requirements.stream()
                .collect(Collectors.toMap(
                        PrdOrdMatReqDTO::getProductionOrderId,
                        Function.identity()
                ));
        if (!requirementByOrder.keySet().containsAll(prdOrdIds)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        Map<ProductionMaterialKey, BigDecimal> requestedByMaterial = new LinkedHashMap<>();
        for (WmsRequestLineDTO line : lines) {
            if (line.getPrdOrdId() == null) {
                continue;
            }
            PrdOrdMatReqDTO requirement = requirementByOrder.get(line.getPrdOrdId());
            if (requirement == null
                    || !Objects.equals(requirement.getProductionOrderCode(), line.getPrdOrdCode())
                    || line.getItemId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            requestedByMaterial.merge(
                    new ProductionMaterialKey(line.getPrdOrdId(), line.getItemId()),
                    BigDecimal.valueOf(line.getReqQuantity()),
                    BigDecimal::add
            );
        }

        Map<ProductionMaterialKey, BigDecimal> requiredByMaterial = new LinkedHashMap<>();
        for (PrdOrdMatReqDTO requirement : requirements) {
            for (PrdOrdMatReqLineDTO material : Objects.requireNonNullElse(
                    requirement.getMaterials(), List.<PrdOrdMatReqLineDTO>of())) {
                requiredByMaterial.merge(
                        new ProductionMaterialKey(
                                requirement.getProductionOrderId(), material.getMaterialId()),
                        Objects.requireNonNullElse(material.getRequiredQuantity(), BigDecimal.ZERO),
                        BigDecimal::add
                );
            }
        }

        requestedByMaterial.forEach((key, requested) -> {
            BigDecimal required = requiredByMaterial.get(key);
            if (required == null || requested.compareTo(required) > 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
        });
    }

    private record ProductionMaterialKey(Long prdOrdId, Long itemId) {
    }
}
