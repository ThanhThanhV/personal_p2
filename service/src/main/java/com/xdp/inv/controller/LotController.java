package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.TaskPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/lot")
@RequiredArgsConstructor
@Slf4j
public class LotController {

    private final LotService lotService;

    /**
     * Tạo lot từ invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chi tiết về lot đã tạo hoặc error
     */
    @PostMapping("/create/{invHeaderId}")
    @ActionMapping(action = TaskPermission.CREATE)
    public ResponseEntity<?> createLotsFromInvHeader(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId) {
        log.info("Nhận yêu cầu tạo lot từ invHeader: {}", invHeaderId);
        try {
            lotService.createLotsFromInvHeader(RequestContext.of(companyId, requester), invHeaderId);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
