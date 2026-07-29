package com.xdp.inv.wms.request.service.command;

import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsRequestCommandService {

    private final WmsRequestHeaderRepo headerRepo;
    private final WmsRequestLineRepo lineRepo;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public void delete(RequestContext context, Long id) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        redisLockService.execute(lockKey, () -> {
            transactionTemplate.executeWithoutResult(status -> deleteLocked(context, id));
            return null;
        });
    }

    private void deleteLocked(RequestContext context, Long id) {
        WmsRequestHeader header = headerRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status,
                    header.getStatus());
        }
        List<WmsRequestLine> lines = lineRepo.findByCompanyIdAndRequestCode(
                context.getCompanyId(), header.getCode());
        if (!lines.isEmpty()) {
            lineRepo.deleteAll(lines);
        }
        headerRepo.delete(header);
        log.info("Deleted WMS Planning Request: {}", header.getCode());
    }
}
