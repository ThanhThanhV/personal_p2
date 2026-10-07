package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;

import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Interface cho việc Gom dữ liệu, Validate và Lưu dữ liệu (Process Save)
 * theo từng loại Yêu cầu Kho (REQ-GR, REQ-GI, REQ-TRANSFER, REQ-ADJ).
 */
public interface WmsRequestProcessSaveHandler {

    boolean supports(String requestType);

    default Map<Long, List<InfoMessageDTO>> validate(RequestContext context, WmsRequestHeaderDTO headerDTO, List<WmsRequestLineDTO> lineDTOs, boolean showError) {
        return Collections.emptyMap();
    }

    default Map<Long, List<InfoMessageDTO>> validate(RequestContext context, WmsRequestHeaderDTO headerDTO, List<WmsRequestLineDTO> lineDTOs) {
        return validate(context, headerDTO, lineDTOs, true);
    }

    default void preProcess(RequestContext context, WmsRequestHeaderDTO headerDTO, List<WmsRequestLineDTO> lineDTOs) {
    }

    default void postProcess(RequestContext context, WmsRequestHeader header, List<WmsRequestLine> lines) {
    }

}
