package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public interface ItemAttributeResponse {

    String getCode();

    String getDataType();

    List<Object> getValues();

}
