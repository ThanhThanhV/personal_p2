package com.xdp.inv.dto.batch;

import com.xdp.inv.dto.RequestContext;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class BatchRequest {
    private Long id;
    private List<ItemImportDataRequest> data;
    private Map<String, Object> parameters;
    private RequestContext requestContext;
}
