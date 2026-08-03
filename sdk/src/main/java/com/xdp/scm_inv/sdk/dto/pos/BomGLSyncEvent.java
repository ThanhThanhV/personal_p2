package com.xdp.scm_inv.sdk.dto.pos;

import com.xdp.lib.dto.RequestContext;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.List;

/**
 * Event fire AFTER_COMMIT của processBomCreate để trigger GL sync.
 * Đảm bảo GL sync chỉ chạy khi toàn bộ kho (B1+B2+B3) đã commit thành công.
 */
@Getter
public class BomGLSyncEvent extends ApplicationEvent {

    private final RequestContext context;
    private final List<Long> headerIds;

    public BomGLSyncEvent(Object source, RequestContext context, List<Long> headerIds) {
        super(source);
        this.context = context;
        this.headerIds = headerIds;
    }
}
