package com.xdp.inv.warehouse_location.service;

import com.xdp.inv.warehouse_location.dto.*;
import com.xdp.inv.warehouse_location.repository.WarehouseLocationOptionsRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Deprecated(forRemoval = true)
public class WarehouseLocationOptionsService {
    private final WarehouseLocationOptionsRepository repository;

    // Một API dùng ba cấp, không cần tải cả cây danh mục xuống trình duyệt.
    public Page<WarehouseLocationOption> locationOptions(
            RequestContext context,
            WarehouseLocationLevel level,
            WarehouseLocationOptionsRequest request,
            int page, int size
    ) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new BusinessException(ValidationCode.warehouse_location_options_company_required);
        }
        if (page < 0 || size < 1 || size > 500) {
            throw new BusinessException(ValidationCode.warehouse_location_options_paging_invalid);
        }
        Objects.requireNonNull(level, "Location level is required");
        Objects.requireNonNull(request, "Location options request is required");
        return repository.locationOptions(context.getCompanyId(), level, request, page, size);
    }

}
