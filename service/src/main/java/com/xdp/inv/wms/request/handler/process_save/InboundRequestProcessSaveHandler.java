package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.*;

/**
 * Strategy Handler xử lý Gom dữ liệu, Enrichment & Validation cho Yêu Cầu Nhập Kho (REQ-GR).
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class InboundRequestProcessSaveHandler extends AbstractWmsRequestProcessSaveHandler {

    @Override
    public boolean supports(String requestType) {
        return ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(requestType);
    }

    @Override
    public void preProcess(RequestContext context, WmsRequestHeaderDTO headerDTO, List<WmsRequestLineDTO> lineDTOs) {
        log.info("Pre-processing Inbound Request (REQ-GR - Yêu cầu Nhập kho): headerCode={}", headerDTO.getCode());
    }

    @Override
    protected void validateLineCustom(
            RequestContext context,
            WmsRequestHeaderDTO headerDTO,
            WmsRequestLineDTO lineDTO,
            WmsReference ref,
            Long lineId,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            boolean showError
    ) {
        // Các kiểm tra cơ bản (vật tư, số lượng, kho, leaf location) đã được thực hiện tự động ở lớp Abstract Base.
        // InboundRequest không cần kiểm tra thêm quy tắc đặc biệt nào khác cho từng dòng.
    }

    @Override
    public void postProcess(RequestContext context, WmsRequestHeader header, List<WmsRequestLine> lines) {
        log.info("Post-processed Inbound Request (REQ-GR - Yêu cầu Nhập kho) successfully: headerCode={}, linesCount={}",
                header.getCode(), lines != null ? lines.size() : 0);
    }
}
