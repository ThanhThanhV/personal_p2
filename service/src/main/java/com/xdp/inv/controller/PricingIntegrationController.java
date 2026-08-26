package com.xdp.inv.controller;

import com.xdp.inv.service.MaterialCostingIntegrationService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.search.ActualUnitCostSearch;
import com.xdp.scm_inv.sdk.dto.search.MaterialCostingStatusSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Doc lai trang thai "Tinh gia xuat kho theo ky" (Periodic Pricing) danh RIENG cho tich hop lien
 * service - dung boi cum Gia thanh mrp-service (MaterialCostingGateway, gate B3.1 + 621 KH giá
 * thanh ke hoach) qua SharedPricingAPI. Khong tinh lai gia - chi doc lai ket qua da co san tu
 * PeriodicPricingService.
 */
@RestController
@RequestMapping("/pricing-integration")
@RequiredArgsConstructor
@Tag(name = "PricingIntegrationController", description = "Pricing Integration Controller (danh cho mrp-service)")
public class PricingIntegrationController {

    private final MaterialCostingIntegrationService materialCostingIntegrationService;

    @PostMapping("/material-costing-status")
    @Operation(summary = "Phuong phap gia von NVL + danh sach ma NVL chua co gia xuat cua 1 ky - dung cho gate B3.1 (cum Gia thanh mrp-service)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getMaterialCostingStatus(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody MaterialCostingStatusSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    materialCostingIntegrationService.getMaterialCostingStatus(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/actual-unit-cost")
    @Operation(summary = "Gia von binh quan thuc te 1 don vi NVL trong ky - dung cho 621 gia thanh ke hoach (cum Gia thanh mrp-service)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getActualUnitCost(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody ActualUnitCostSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    materialCostingIntegrationService.getActualUnitCost(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
