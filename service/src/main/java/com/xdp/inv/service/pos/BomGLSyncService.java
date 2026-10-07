package com.xdp.inv.service.pos;

import com.xdp.inv.integration.IntegrationService;
import com.xdp.scm_inv.sdk.dto.pos.BomGLSyncEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * GL sync cho luồng BOM — chạy SAU KHI toàn bộ TX kho (B1+B2+B3) commit.
 * Đảm bảo: kho lỗi → TX rollback → event không fire → GL không chạy.
 * GL lỗi → chỉ log, không ảnh hưởng kho đã commit.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BomGLSyncService {

    private final IntegrationService integrationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onBomGLSync(BomGLSyncEvent event) {
        var context = event.getContext();
        log.info("---> BomGLSyncService.onBomGLSync() ---> headerIds={}, cid={}", event.getHeaderIds(), context.getCompanyId());

        for (Long headerId : event.getHeaderIds()) {
            try {
                integrationService.syncErpGL(
                        context, headerId, event.getPostableAccountCodes());
                log.info("---> BomGLSyncService.onBomGLSync() ---> GL sync OK headerId={}", headerId);
            } catch (Exception e) {
                log.error("---> BomGLSyncService.onBomGLSync() ---> GL sync FAILED headerId={}: {}", headerId, e.getMessage(), e);
            }
        }
    }
}
