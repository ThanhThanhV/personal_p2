/*
package com.xdp.inv.controller;

import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.service.SerialService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/wms/serial")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "SerialController", description = "SerialController")
public class SerialController {

    private final SerialService serialService;

    @PostMapping("/search")
    @Operation(summary = "Search serial")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) SerialFilter filter,
            @Parameter(description = "Pageable configuration") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialService.search(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
*/
