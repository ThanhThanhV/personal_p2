package com.xdp.inv.wms.pipeline;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pipeline Pattern Context: Holds execution context data across pipeline steps
 * for Layer 3 (Planning), Layer 2 (Logistics/Allocation), and Layer 1 (Physical Stock).
 */
public class WmsPipelineContext {
    public static final String REQUEST_LINES_ATTRIBUTE = "wms.request.lines";
    private final RequestContext requestContext;
    private final InvHeaderDTO headerDTO;
    private final List<InvTransactionDTO> transactionDTOs;
    private final Map<String, Object> attributes = new HashMap<>();

    public WmsPipelineContext(RequestContext requestContext, InvHeaderDTO headerDTO, List<InvTransactionDTO> transactionDTOs) {
        this.requestContext = requestContext;
        this.headerDTO = headerDTO;
        this.transactionDTOs = transactionDTOs;
    }

    public RequestContext getRequestContext() {
        return requestContext;
    }

    public InvHeaderDTO getHeaderDTO() {
        return headerDTO;
    }

    public List<InvTransactionDTO> getTransactionDTOs() {
        return transactionDTOs;
    }

    public void setAttribute(String key, Object value) {
        attributes.put(key, value);
    }

    public Object getAttribute(String key) {
        return attributes.get(key);
    }
}
