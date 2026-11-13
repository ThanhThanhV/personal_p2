package com.xdp.inv.controller;

import com.xdp.inv.dto.filter.PricingBalanceFilter;
import com.xdp.inv.dto.filter.PricingConfigFilter;
import com.xdp.inv.dto.response.RevaluationResult;
import com.xdp.inv.job.service.business.PeriodicPricingService;
import com.xdp.inv.service.PricingRunService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;

@Slf4j
@RestController
@RequestMapping("/pricing-run")
@RequiredArgsConstructor
@Tag(name = "PricingRunController", description = "Pricing Run Controller")

public class PricingRunController {

    private final PricingRunService pricingRunService;
    private final PeriodicPricingService periodicPricingService;

    @PostMapping
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Year") @RequestParam(value = "year") int year,
            @Parameter(description = "Month") @RequestParam(value = "month") int month
            ) {
        try {
            YearMonth period = YearMonth.of(year, month);
            periodicPricingService.calculate(RequestContext.of(cid, uid), period, "MANUAL");
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/sync-gl")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> syncGL(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Year") @RequestParam(value = "year") int year,
            @Parameter(description = "Month") @RequestParam(value = "month") int month
    ) {
        try {
            YearMonth period = YearMonth.of(year, month);
            RevaluationResult result = periodicPricingService.reValuation(RequestContext.of(cid, uid), period);
            periodicPricingService.syncGL(result, RequestContext.of(cid, uid));
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/error-detail/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findErrorDetailById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Id") @PathVariable("id") Long id,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(pricingRunService
                    .findErrorById(RequestContext.of(cid, uid), id, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/balance/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findBalanceById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Id") @PathVariable("id") Long id,
            @Parameter(description = "Payload Search") @RequestBody PricingBalanceFilter search,
            @Parameter(description = "Item code") @RequestParam(value = "itemCode") String itemCode,
            @Parameter(description = "Level") @RequestParam(value = "level", defaultValue = "#") String level,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(pricingRunService
                    .findBalanceById(RequestContext.of(cid, uid), id, search, itemCode, level, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/balance")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findBalance(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody PricingBalanceFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(pricingRunService
                    .findBalance(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody PricingConfigFilter search,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(pricingRunService
                    .findByCompanyId(RequestContext.of(cid, uid), pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/get-by-period")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByPeriod(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Year") @RequestParam(value = "year") int year,
            @Parameter(description = "Month") @RequestParam(value = "month") int month
    ) {
        try {
            YearMonth period = YearMonth.of(year, month);
            return ResponseUtils.handlerSuccess(pricingRunService
                    .findByCompanyIdAndPeriod(RequestContext.of(cid, uid), period));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
