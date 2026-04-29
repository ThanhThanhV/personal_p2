/*
package com.xdp.inv.controller;

import com.xdp.inv.dto.ScanEventDTO;
import com.xdp.inv.service.ScanEventService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/scan-event")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ScanEventController", description = "Scan Event Controller")
public class ScanEventController {

    final ScanEventService service;

    @PostMapping
    @Operation(summary = "Create Scan Event")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @RequestBody ScanEventDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.create(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/get-new/{headerId}")
    @Operation(summary = "Get pending scan events by headerId")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getNewEvents(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable HeaderID") @PathVariable Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getNewEvents(RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/count/{headerId}")
    @Operation(summary = "Count new scan events by headerId")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countNewEvents(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable HeaderID") @PathVariable Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.countNewEvents(RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/confirm/{id}")
    @Operation(summary = "Confirm scan event")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> confirm(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            service.confirmEvent(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/reject/{id}")
    @Operation(summary = "Reject scan event")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> reject(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            service.rejectEvent(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/mark-processed/{id}")
    @Operation(summary = "Mark scan event processed (DB only)")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> markProcessed(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            service.markProcessed(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/sync-redis")
    @Operation(summary = "Force sync all pending scan events to Redis")
    @ActionMapping(action = ApplicationPermission.ADMIN)
    public ResponseEntity<?> syncAllToRedis(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.syncAllNewEventsToRedis(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/cleanup")
    @Operation(summary = "Manual cleanup expired scan events")
    @ActionMapping(action = ApplicationPermission.ADMIN)
    public ResponseEntity<?> cleanupExpiredEvents() {
        try {
            service.cleanupExpiredEvents();
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}*/
