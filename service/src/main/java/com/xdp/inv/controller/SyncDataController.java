package com.xdp.inv.controller;

import com.xdp.inv.job.service.business.PeriodicPricingService;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.SyncInvoiceService;
import com.xdp.inv.service.SyncTransactionService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/sync-data")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "SyncDataController", description = "Sync Data Controller")
public class SyncDataController {

    final SyncInvoiceService syncInvoiceService;
    final SyncTransactionService syncTransactionService;
    final PoReceivingBalanceService poReceivingBalanceService;
    final PeriodicPricingService periodicPricingService;

    @PostMapping("/invoice/allocation")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> invoiceAllocation(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody Map<String, Object> request
    ) {
        try {
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(cid);
            eventRequest.setPayload(request);
            return ResponseUtils.handlerSuccess(syncTransactionService.processSync(eventRequest));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/invoice/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> invoiceAdjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Requests") @RequestBody List<Map<String, Object>> requests
    ) {
        try {
            EventRequest<List<Map<String, Object>>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(cid);
            eventRequest.setPayload(requests);
            return ResponseUtils.handlerSuccess(syncInvoiceService.processSync(eventRequest, true));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/po-receiving-balance")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> syncFromGrHeaderCodes(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload GrHeaderCodes") @RequestBody Set<String> grHeaderCodes
    ) {
        try {
            poReceivingBalanceService.syncFromGrHeaderCodes(RequestContext.of(cid, uid), grHeaderCodes);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("test-periodic-pricing")
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> calculatePeriodicPricing(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam int year,
            @RequestParam int month
    ) {
        try {
            YearMonth period = YearMonth.of(year, month);
            RequestContext context = RequestContext.of(cid, uid);
            periodicPricingService.calculate(context, period, "manual");
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
