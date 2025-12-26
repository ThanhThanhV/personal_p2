package com.xdp.inv.handler.import_data;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

import java.util.List;

public interface ImportHandler {

    ApplicationConstants.TransactionType getType();

    ImportResult importData(RequestContext context, List<InvHeaderDTO> headers);

}
