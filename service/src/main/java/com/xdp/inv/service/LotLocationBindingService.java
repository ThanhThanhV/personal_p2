package com.xdp.inv.service;

import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Điểm tương thích cho Put-away. Binding catalog là khóa phạm vi lúc GR sử dụng:
 * WAREHOUSE hoặc LOCATION độc lập. Put-away không được cộng thêm binding Location.
 */
@Service
public class LotLocationBindingService {

    /** Không thay đổi binding; vị trí tồn thực tế do ItemLocation/Lot movement quản lý. */
    public void recordPutAwayBindings(RequestContext context, List<WmsTaskLine> completedLines) {
        // Intentionally no-op.
    }
}
