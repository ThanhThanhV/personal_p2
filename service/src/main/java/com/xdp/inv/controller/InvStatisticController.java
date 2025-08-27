package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvStatisticRequest;
import com.xdp.inv.dto.response.InvStatisticResponse;
import com.xdp.inv.dto.search.InvStatisticSearch;
import com.xdp.inv.service.InvStatisticService;
import com.xdp.inv.utils.TaskPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/inv-statistic")
@RequiredArgsConstructor
@Slf4j
public class InvStatisticController {

    private final InvStatisticService invStatisticService;

    /**
     * Tạo mới InvStatistic
     */
    @PostMapping
    @ActionMapping(action = TaskPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvStatisticRequest request) {
        log.info("Nhận yêu cầu tạo InvStatistic: {}", request.getCode());
        try {
            return ResponseUtils.handlerSuccess(invStatisticService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Cập nhật InvStatistic
     */
    @PutMapping("/{id}")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @RequestBody InvStatisticRequest request) {
        log.info("Nhận yêu cầu cập nhật InvStatistic với id: {}", id);
        try {
            return ResponseUtils.handlerSuccess(invStatisticService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Lấy InvStatistic theo ID
     */
    @GetMapping("/{id}")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        log.info("Nhận yêu cầu lấy InvStatistic với id: {}", id);
        try {
            return ResponseUtils.handlerSuccess(invStatisticService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm kiếm InvStatistic với phân trang
     */
    @PostMapping("/search")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvStatisticSearch search,
            Pageable pageable) {
        log.info("Nhận yêu cầu tìm kiếm InvStatistic");
        try {
            Page<InvStatisticResponse> response = invStatisticService.search(RequestContext.of(companyId, requester), search, pageable);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
