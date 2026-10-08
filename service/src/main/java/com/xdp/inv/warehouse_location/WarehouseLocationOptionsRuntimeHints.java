package com.xdp.inv.warehouse_location;

import com.xdp.inv.warehouse_location.dto.WarehouseLocationOption;
import com.xdp.inv.warehouse_location.dto.WarehouseLocationOptionsRequest;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@RegisterReflectionForBinding({WarehouseLocationOption.class, WarehouseLocationOptionsRequest.class})
public class WarehouseLocationOptionsRuntimeHints {
}
