package com.xdp.inv.controller;

import com.xdp.inv.service.SyncInvoiceService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/sync-data")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "SyncDataController", description = "Sync Data Controller")
public class SyncDataController {

    final SyncInvoiceService syncInvoiceService;

    @PostMapping("/invoice/adjust")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> invoiceAdjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody Map<String, Object> request
    ) {
        try {
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setCompanyId(cid);
            eventRequest.setPayload(request);
            return ResponseUtils.handlerSuccess(syncInvoiceService.processSync(eventRequest, true));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
