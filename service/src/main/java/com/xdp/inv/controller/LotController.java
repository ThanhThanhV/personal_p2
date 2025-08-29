package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotMergeRequest;
import com.xdp.inv.dto.request.LotSplitRequest;
import com.xdp.inv.dto.request.LotTransferRequest;
import com.xdp.inv.dto.search.LotSearch;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.TaskPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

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

    /**
     * Tách lot thành nhiều lot nhỏ hơn
     *
     * @param requests Thông tin tách lot
     * @return Response chi tiết về việc tách lot
     */
    @PostMapping("/split")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> splitLot(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody List<LotSplitRequest> requests) {
        log.info("Nhận yêu cầu tách lot từ {} nguồn", requests != null ? requests.size() : 0);
        try {
            Map<String, Object> response = lotService.splitLot(RequestContext.of(companyId, requester), requests);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Merge nhiều lot thành một lot duy nhất
     *
     * @param request Thông tin merge lot
     * @return Response chi tiết về việc merge lot
     */
    @PostMapping("/merge")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> mergeLots(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotMergeRequest request) {
        log.info("Nhận yêu cầu merge lot: {}", request.getSource());
        try {
            lotService.mergeLots(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Merge nhiều lot thành một lot duy nhất
     *
     * @param request Thông tin merge lot
     * @return Response chi tiết về việc merge lot
     */
    @PostMapping("/transfer")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> mergeLots(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotTransferRequest request) {
        try {
            lotService.transferLots(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


//    /**
//     * Điều chỉnh số lượng của lot
//     *
//     * @param request Thông tin điều chỉnh lot
//     * @return Response chi tiết về việc điều chỉnh lot
//     */
//    @PostMapping("/adjust")
//    @ActionMapping(action = TaskPermission.UPDATE)
//    public ResponseEntity<?> adjustLot(
//            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
//            @RequestHeader("uid") String requester,
//            @RequestBody LotAdjustRequest request) {
//        log.info("Nhận yêu cầu điều chỉnh lot: {}", request.getLotId());
//        try {
//            LotAdjustResponse response = lotService.adjustLot(RequestContext.of(companyId, requester), request);
//            return ResponseUtils.handlerSuccess(response);
//        } catch (Exception e) {
//            return ResponseUtils.handlerException(e);
//        }
//    }
//

    /**
     * Tìm kiếm tất cả lot theo invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chi tiết về danh sách lot
     */
    @PostMapping("/inv-header/{invHeaderId}")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findLotsByInvHeader(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotSearch search,
            @PathVariable Long invHeaderId,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.findLotsByInvHeader(RequestContext.of(companyId, requester), invHeaderId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


    /**
     * Tìm kiếm tất cả
     *
     * @return Response chi tiết về danh sách lot
     */
    @PostMapping("/search")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotSearch search,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.search(RequestContext.of(companyId, requester), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


    /**
     * Đếm số lượng lot theo invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chứa số lượng lot
     */
    @GetMapping("/count/by-inv-header/{invHeaderId}")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> countLotsByInvHeader(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId) {
        log.info("Nhận yêu cầu đếm lot theo invHeader: {}", invHeaderId);
        try {
            Long count = lotService.countLotsByInvHeader(RequestContext.of(companyId, requester), invHeaderId);
            return ResponseUtils.handlerSuccess(Map.of("count", count));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Lấy toàn bộ lịch sử giao dịch của một lot (LotDetail)
     */
    @GetMapping("/{lotMasterId}/history")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getLotHistory(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotMasterId,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotHistory(RequestContext.of(companyId, requester), lotMasterId, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
