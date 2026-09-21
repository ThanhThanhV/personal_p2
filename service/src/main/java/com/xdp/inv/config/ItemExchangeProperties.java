package com.xdp.inv.config;

import lombok.Getter;
import lombok.Setter;
import java.util.HashSet;
import java.util.Set;

/** Cấu hình nspace.item-exchange trong application của từng môi trường. */
@Getter
@Setter
public class ItemExchangeProperties {
    /**
     * false: chỉ dùng chiều khai báo; true: cho company được phép tự suy chiều ngược 1/rate
     * và kiểm tra mọi đường đi/chu trình nhất quán. BOX -> EA rate=24 cho phép 48 EA -> 2 BOX.
     * Bật sau nghiệm thu staging; không thay đổi snapshot cũ hoặc cơ chế Redis lock.
     */
    private boolean bidirectionalEnabled;

    /** Company được phép dùng hai chiều. Danh sách rỗng hoặc thiếu company => chỉ dùng một chiều. */
    private Set<Long> useCompanies = new HashSet<>();

    public boolean isBidirectionalEnabledForCompany(Long companyId) {
        return bidirectionalEnabled && companyId != null && useCompanies != null && useCompanies.contains(companyId);
    }
}