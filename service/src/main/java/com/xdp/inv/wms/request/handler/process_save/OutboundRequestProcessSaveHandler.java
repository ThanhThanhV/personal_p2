package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class OutboundRequestProcessSaveHandler extends AbstractWmsRequestProcessSaveHandler {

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
}
