package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotAllocationRequest;
import com.xdp.inv.dto.request.LotPickRequest;
import com.xdp.inv.dto.request.LotSplitRequest;
import com.xdp.inv.dto.request.LotTransferRequest;
import com.xdp.inv.dto.response.LotAllocationResponse;
import com.xdp.inv.dto.response.LotPickResponse;
import com.xdp.inv.dto.search.LotItemSearch;
import com.xdp.inv.dto.search.LotSearch;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ApplicationPermission;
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
    @ActionMapping(action = ApplicationPermission.CREATE)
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
    @ActionMapping(action = ApplicationPermission.UPDATE)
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
    @PostMapping("/transfer")
    @ActionMapping(action = ApplicationPermission.UPDATE)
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


    /**
     * Điều chỉnh số lượng của lot
     *
     * @param lotId    ID của lot cần điều chỉnh
     * @param quantity Số lượng điều chỉnh (dương = tăng, âm = giảm)
     * @param reason   Lý do điều chỉnh
     * @return Response thành công hoặc lỗi
     */
    @PostMapping("/{lotId}/adjust")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> adjustLotQuantity(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotId,
            @RequestParam Double quantity,
            @RequestParam String reason) {
        log.info("Nhận yêu cầu điều chỉnh lot: {} với số lượng: {}, lý do: {}", lotId, quantity, reason);
        try {
            lotService.adjustLotQuantity(RequestContext.of(companyId, requester), lotId, quantity, reason);
            return ResponseUtils.handlerSuccess("Đã điều chỉnh lot thành công");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Đóng lot
     *
     * @param lotId  ID của lot cần đóng
     * @param reason Lý do đóng lot
     * @return Response thành công hoặc lỗi
     */
    @PostMapping("/{lotId}/close")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> closeLot(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotId,
            @RequestParam String reason) {
        log.info("Nhận yêu cầu đóng lot: {} với lý do: {}", lotId, reason);
        try {
            lotService.closeLot(RequestContext.of(companyId, requester), lotId, reason);
            return ResponseUtils.handlerSuccess("Đã đóng lot thành công");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm kiếm tất cả lot theo invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chi tiết về danh sách lot
     */
    @PostMapping("/inv-header/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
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
    @ActionMapping(action = ApplicationPermission.VIEW)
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
    @ActionMapping(action = ApplicationPermission.VIEW)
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
     * Lấy lịch sử đầy đủ của một lot
     *
     * @param lotId ID của lot
     * @return Danh sách LotDetail theo thứ tự thời gian
     */
    @GetMapping("/history/{lotId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotHistory(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotId,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotFullHistory(RequestContext.of(companyId, requester), lotId, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Lấy toàn bộ lot theo itemId và warehouseId
     *
     * @return Danh sách lot
     */
    @PostMapping("/item/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotsByItemIdAndWarehouseId(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotItemSearch search) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotsByItemIdAndWarehouseId(RequestContext.of(companyId, requester), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tính toán phân bổ lot cho giao dịch xuất hàng
     *
     * @param request Thông tin yêu cầu phân bổ lot
     * @return Response chứa kết quả phân bổ lot
     */
    @PostMapping("/allocation/calculate")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> calculateLotAllocation(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotAllocationRequest request) {
        log.info("Nhận yêu cầu tính toán phân bổ lot cho item: {}, warehouse: {}, số lượng: {}",
                request.getItemId(), request.getWarehouseId(), request.getRequiredQuantity());
        try {
            LotAllocationResponse response = lotService.calculateLotAllocation(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Thực hiện phân bổ lot và cập nhật số lượng
     *
     * @param request Thông tin yêu cầu phân bổ lot
     * @return Response chứa kết quả thực hiện phân bổ lot
     */
    @PostMapping("/allocation/execute")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> executeLotAllocation(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotAllocationRequest request) {
        log.info("Nhận yêu cầu thực hiện phân bổ lot cho item: {}, warehouse: {}, số lượng: {}",
                request.getItemId(), request.getWarehouseId(), request.getRequiredQuantity());
        try {
            LotAllocationResponse response = lotService.executeLotAllocation(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tính toán PICK lot cho đơn mua hàng
     *
     * @param request Thông tin yêu cầu PICK lot
     * @return Response chứa kết quả tính toán PICK lot
     */
    @PostMapping("/pick/calculate")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> calculateLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotPickRequest request) {
        try {
            return ResponseUtils.handlerSuccess(lotService.calculateLotPick(RequestContext.of(companyId, requester), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Thực hiện PICK lot cho đơn mua hàng
     *
     * @param request Thông tin yêu cầu PICK lot
     * @return Response chứa kết quả thực hiện PICK lot
     */
    @PostMapping("/pick/execute")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> executeLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotPickRequest request) {
        try {

            return ResponseUtils.handlerSuccess(lotService.executeLotPick(RequestContext.of(companyId, requester), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Reserve lot (giữ lot để xuất nhưng chưa trừ thực tế)
     *
     * @param request Thông tin yêu cầu reserve lot
     * @return Response chứa kết quả reserve lot
     */
    @PostMapping("/pick/reserve")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> reserveLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotPickRequest request) {
        try {
            LotPickResponse response = lotService.reserveLotPick(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Phê duyệt PICK - trừ thực tế số lượng lot
     *
     * @param invHeaderId ID của invHeader
     * @return Response chứa kết quả phê duyệt
     */
    @PostMapping("/pick/approve/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> approveLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId) {
        log.info("Nhận yêu cầu phê duyệt PICK cho invHeader: {}", invHeaderId);
        try {
            Map<String, Object> response = lotService.approveLotPick(RequestContext.of(companyId, requester), invHeaderId);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Hủy PICK - giải phóng lot đã reserve
     *
     * @param invHeaderId ID của invHeader
     * @param reason      Lý do hủy
     * @return Response chứa kết quả hủy
     */
    @PostMapping("/pick/cancel/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId,
            @RequestParam String reason) {
        log.info("Nhận yêu cầu hủy PICK cho invHeader: {}, lý do: {}", invHeaderId, reason);
        try {
            Map<String, Object> response = lotService.cancelLotPick(RequestContext.of(companyId, requester), invHeaderId, reason);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Xử lý PICK hết hạn - tự động hủy các PICK đã hết hạn
     *
     * @return Response chứa kết quả xử lý
     */
    @PostMapping("/pick/process-expired")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> processExpiredPicks(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        log.info("Nhận yêu cầu xử lý PICK hết hạn");
        try {
            Map<String, Object> response = lotService.processExpiredPicks(RequestContext.of(companyId, requester));
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
