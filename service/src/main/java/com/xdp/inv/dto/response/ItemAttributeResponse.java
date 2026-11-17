package com.xdp.inv.dto.response;

import java.util.List;

@Deprecated(forRemoval = true)
public interface ItemAttributeResponse {

    String getCode();

    String getDataType();

    List<Object> getValues();

}
