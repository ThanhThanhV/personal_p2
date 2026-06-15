package com.xdp.inv.controller;

import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.job.service.business.PeriodicPricingService;
import com.xdp.inv.model.PricingConfig;
import com.xdp.inv.repository.PricingConfigRepo;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Parameter;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/test")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TestController {

    @Autowired
    private PeriodicPricingService service;
    @Autowired
    private PricingConfigRepo pricingConfigRepo;

    @PostMapping("")
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> test(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam int year,
            @RequestParam int month
    ) {
        try {
            YearMonth period = YearMonth.of(year, month);
            RequestContext context = RequestContext.of(cid, uid);
            PricingConfig configCore = pricingConfigRepo.findAll().get(0);
            PricingConfigData config = new PricingConfigData();
            config.setConfig(configCore);
            config.setPricingMethods(Set.of("SC"));
            service.calculate(context, config, period);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
