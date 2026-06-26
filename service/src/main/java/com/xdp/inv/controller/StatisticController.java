/*
package com.xdp.inv.controller;

import com.xdp.inv.service.StatisticService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/statistic")
@RequiredArgsConstructor
@Slf4j
public class StatisticController {

    private final StatisticService statisticService;

    */
/**
     * Tạo thống kê kho lưu trữ cho site và warehouse cụ thể
     *
     * @param siteId      ID của site
     * @param warehouseId ID của warehouse
     * @return Response kết quả thống kê
     *//*

    @PostMapping("/warehouse/{siteId}/{warehouseId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createWarehouseStatistic(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId) {
        log.info("Nhận yêu cầu tạo thống kê kho lưu trữ cho siteId: {}, warehouseId: {}", siteId, warehouseId);
        try {
            statisticService.createStatisticWarehouse(RequestContext.of(companyId, requester), siteId, warehouseId);
            return ResponseUtils.handlerSuccess("Tạo thống kê kho lưu trữ thành công");
        } catch (Exception e) {
            log.error("Lỗi khi tạo thống kê kho lưu trữ: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Tạo thống kê kho lưu trữ cho tất cả warehouse trong site
     *
     * @param siteId ID của site
     * @return Response kết quả thống kê
     *//*

    @PostMapping("/warehouse/site/{siteId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createWarehouseStatisticForSite(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId) {
        log.info("Nhận yêu cầu tạo thống kê kho lưu trữ cho toàn bộ site: {}", siteId);
        try {
            statisticService.createStatisticWarehouseForSite(RequestContext.of(companyId, requester), siteId);
            return ResponseUtils.handlerSuccess("Tạo thống kê kho lưu trữ cho site thành công");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Tạo thống kê kho lưu trữ cho tất cả site và warehouse
     *
     * @return Response kết quả thống kê
     *//*

    @PostMapping("/warehouse/all")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createWarehouseStatisticForAll(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        log.info("Nhận yêu cầu tạo thống kê kho lưu trữ cho toàn bộ hệ thống");
        try {
            statisticService.createStatisticWarehouseForAll(RequestContext.of(companyId, requester));
            return ResponseUtils.handlerSuccess("Tạo thống kê kho lưu trữ cho toàn bộ hệ thống thành công");
        } catch (Exception e) {
            log.error("Lỗi khi tạo thống kê kho lưu trữ cho toàn bộ hệ thống: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Lấy thông tin thống kê kho lưu trữ cho site và warehouse cụ thể
     *
     * @param siteId      ID của site
     * @param warehouseId ID của warehouse
     * @return Response thông tin thống kê
     *//*

    @GetMapping("/warehouse/{siteId}/{warehouseId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseStatistic(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId,
            @PathVariable Long warehouseId) {
        log.info("Nhận yêu cầu lấy thống kê kho lưu trữ cho siteId: {}, warehouseId: {}", siteId, warehouseId);
        try {
            Map<String, Object> result = statisticService.getWarehouseStatistic(RequestContext.of(companyId, requester), siteId, warehouseId);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception e) {
            log.error("Lỗi khi lấy thống kê kho lưu trữ: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    */
/**
     * Lấy thông tin thống kê kho lưu trữ cho toàn bộ site
     *
     * @param siteId ID của site
     * @return Response thông tin thống kê
     *//*

    @GetMapping("/warehouse/site/{siteId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getWarehouseStatisticForSite(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long siteId) {
        log.info("Nhận yêu cầu lấy thống kê kho lưu trữ cho site: {}", siteId);
        try {
            Map<String, Object> result = statisticService.getWarehouseStatisticForSite(RequestContext.of(companyId, requester), siteId);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception e) {
            log.error("Lỗi khi lấy thống kê kho lưu trữ cho site: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }
}
*/
