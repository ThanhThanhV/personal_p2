package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.request.ItemImportRequest;
import com.xdp.inv.dto.respons.ItemImportResponse;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.ExcelImportService;
import com.xdp.inv.service.ExcelTemplateService;
import com.xdp.inv.utils.TaskPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/item")
@RequiredArgsConstructor
public class ItemController {

    @Autowired
    private ItemService itemService;
    
    @Autowired
    private ExcelImportService excelImportService;
    
    @Autowired
    private ExcelTemplateService excelTemplateService;

    @PostMapping
    @Operation(summary = "Create new item")
    @ActionMapping(action = TaskPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody ItemRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing item")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody ItemRequest request) {
        try {
            return ResponseUtils.handlerSuccess(itemService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable item")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.enable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable item")
    @ActionMapping(action = TaskPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.disable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get item by ID")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/search")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param type") @RequestParam(value = "type", defaultValue = "-1") Long goodsTypeId,
            @Parameter(description = "Param group") @RequestParam(value = "group", defaultValue = "-1") Long goodsGroupId ,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.findSearch(RequestContext.of(companyId, requester), keyword,goodsTypeId,goodsGroupId, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/suggest")
    @Operation(summary = "Get all items with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getSuggest(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(itemService.getSuggest(RequestContext.of(companyId, requester), keyword,pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/import")
    @Operation(summary = "Import items from Excel file")
    @ActionMapping(action = TaskPermission.CREATE)
    public ResponseEntity<?> importFromExcel(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "skipHeader", defaultValue = "true") Boolean skipHeader,
            @RequestParam(value = "updateExisting", defaultValue = "false") Boolean updateExisting) {
        try {
            if (file.isEmpty()) {
                return ResponseUtils.handlerException(new IllegalArgumentException("File không được để trống"));
            }
            
            String fileName = file.getOriginalFilename();
            if (fileName == null || (!fileName.endsWith(".xlsx") && !fileName.endsWith(".xls"))) {
                return ResponseUtils.handlerException(new IllegalArgumentException("Chỉ hỗ trợ file Excel (.xlsx, .xls)"));
            }
            
            ItemImportResponse result = excelImportService.importItems(
                RequestContext.of(companyId, requester), 
                file, 
                skipHeader, 
                updateExisting
            );
            
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("/import/validate")
    @Operation(summary = "Validate Excel file before import")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> validateExcelFile(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "skipHeader", defaultValue = "true") Boolean skipHeader) {
        try {
            if (file.isEmpty()) {
                return ResponseUtils.handlerException(new IllegalArgumentException("File không được để trống"));
            }
            
            String fileName = file.getOriginalFilename();
            if (fileName == null || (!fileName.endsWith(".xlsx") && !fileName.endsWith(".xls"))) {
                return ResponseUtils.handlerException(new IllegalArgumentException("Chỉ hỗ trợ file Excel (.xlsx, .xls)"));
            }
            
            // Chỉ validate, không import
            ItemImportResponse result = excelImportService.importItems(
                RequestContext.of(companyId, requester), 
                file, 
                skipHeader, 
                false
            );
            
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/import/template")
    @Operation(summary = "Download Excel template for item import")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<byte[]> downloadTemplate(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        try {
            byte[] templateBytes = excelTemplateService.createItemImportTemplate();
            
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"item-import-template.xlsx\"")
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(templateBytes);
        } catch (Exception ex) {
            throw new RuntimeException("Không thể tải template", ex);
        }
    }

}