package com.xdp.inv.handler.export;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

public interface ExportHandler {

    ApplicationConstants.BusinessType getType();

    ApplicationConstants.TemplateType getTemplate();

    ExportResult process(RequestContext context, ExportRequest request);

}
