package com.xdp.inv.controller;

import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.inv.service.pos.PosService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("public")
@RequiredArgsConstructor
@Tag(name = "Public", description = "public API ")
@Slf4j
public class PosApi {
    private final PosService service;

    @PostMapping("do-api")
    @ActionMapping(action = Permission.CREATE)
    @Operation(summary = "Create Delivery Order Api", description = "Create Delivery Order Api", tags = {"So Order"})
    @Parameter(in = ParameterIn.HEADER, description = "Addition Key to bypass authen", name = "key", schema = @Schema(implementation = String.class))
    protected ResponseEntity create(@Parameter(description = "Id of Company") @RequestHeader Long cid, @Parameter(description = "Id of User") @RequestHeader String uid, @RequestBody DoHeaderDTO payload) {
        try {
            log.info(">>> deliDate nhận được: {}", payload.getDeliDate());
            System.out.println(">>> deliDate: " + payload.getDeliDate());
            // log thêm đoạn để biết hệ thống cộng thêm h vào date() hay ko
            return ResponseUtils.handlerSuccess(service.create(cid, uid, payload));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    @PostMapping("do-api/sync-cancel")
    @ActionMapping(action = Permission.CREATE)
    protected ResponseEntity syncCancel(@Parameter(description = "Id of Company") @RequestHeader Long cid, @Parameter(description = "Id of User") @RequestHeader String uid, @RequestBody DoHeaderDTO request) {
        try {
            return ResponseUtils.handlerSuccess(service.processSynCancel(cid, uid, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("do-api/sync-invoice")
    @ActionMapping(action = Permission.CREATE)
    protected ResponseEntity syncInvoice(@Parameter(description = "Id of Company") @RequestHeader Long cid, @Parameter(description = "Id of User") @RequestHeader String uid, @RequestBody DoHeaderDTO request) {
        try {
            return ResponseUtils.handlerSuccess(service.processSynInvoice(cid, uid, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

}
