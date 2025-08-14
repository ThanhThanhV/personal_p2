package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.respons.ItemImportResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class ExcelImportService {

    private final ItemRepo itemRepo;
    private final CategoryService categoryService;

    @Transactional
    public ItemImportResponse importItems(RequestContext context, MultipartFile file, boolean skipHeader, boolean updateExisting) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int successCount = 0;
        int errorCount = 0;
        int totalRows = 0;

        try (InputStream is = file.getInputStream()) {
            Workbook workbook = new XSSFWorkbook(is);
            Sheet sheet = workbook.getSheetAt(0);

            int startRow = skipHeader ? 1 : 0;
            totalRows = sheet.getPhysicalNumberOfRows() - startRow;

            for (int i = startRow; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;

                try {
                    ItemRequest itemRequest = parseRowToItemRequest(row);
                    if (itemRequest != null) {
                        if (updateExisting) {
                            updateOrCreateItem(context, itemRequest);
                        } else {
                            createItem(context, itemRequest);
                        }
                        successCount++;
                    }
                } catch (Exception e) {
                    errorCount++;
                    String errorMsg = String.format("Row %d: %s", i + 1, e.getMessage());
                    errors.add(errorMsg);
                    log.error("Error processing row {}: {}", i + 1, e.getMessage(), e);
                }
            }

            workbook.close();
        } catch (IOException e) {
            String errorMsg = "Failed to read Excel file: " + e.getMessage();
            errors.add(errorMsg);
            log.error("Failed to read Excel file", e);
        }

        return ItemImportResponse.builder()
                .totalRows(totalRows)
                .successCount(successCount)
                .errorCount(errorCount)
                .errors(errors)
                .warnings(warnings)
                .message(buildImportMessage(successCount, errorCount, totalRows))
                .build();
    }

    private ItemRequest parseRowToItemRequest(Row row) {
        if (row == null) return null;

        // Đọc các cột từ Excel theo thứ tự
        String code = getCellValueAsString(row.getCell(0)); // Cột A - Code
        String name = getCellValueAsString(row.getCell(1)); // Cột B - Name
        String description = getCellValueAsString(row.getCell(2)); // Cột C - Description
        String unit = getCellValueAsString(row.getCell(3)); // Cột D - Unit
        String sku = getCellValueAsString(row.getCell(4)); // Cột E - SKU
        
        // Kiểm tra dữ liệu bắt buộc
        if (StringUtils.isBlank(code) || StringUtils.isBlank(name) || StringUtils.isBlank(unit)) {
            throw new BusinessException("Code, Name và Unit là bắt buộc");
        }

        return ItemRequest.builder()
                .code(code.trim())
                .name(name.trim())
                .description(description != null ? description.trim() : "")
                .unit(unit.trim())
                .sku(sku != null ? sku.trim() : "")
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    private String getCellValueAsString(Cell cell) {
        if (cell == null) return null;
        
        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                } else {
                    return String.valueOf((long) cell.getNumericCellValue());
                }
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                return cell.getCellFormula();
            default:
                return null;
        }
    }

    private void createItem(RequestContext context, ItemRequest request) {
        // Kiểm tra item đã tồn tại
        Optional<Item> existingItem = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode());
        if (existingItem.isPresent()) {
            throw new BusinessException("Item với code '" + request.getCode() + "' đã tồn tại");
        }

        // Tạo item mới
        Item item = Item.of(context, request);
        itemRepo.save(item);
    }

    private void updateOrCreateItem(RequestContext context, ItemRequest request) {
        Optional<Item> existingItem = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode());
        
        if (existingItem.isPresent()) {
            // Cập nhật item hiện có
            Item item = existingItem.get();
            item.updateFrom(context, request);
            itemRepo.save(item);
        } else {
            // Tạo item mới
            createItem(context, request);
        }
    }

    private String buildImportMessage(int successCount, int errorCount, int totalRows) {
        if (errorCount == 0) {
            return String.format("Import thành công %d/%d items", successCount, totalRows);
        } else if (successCount == 0) {
            return String.format("Import thất bại: %d errors", errorCount);
        } else {
            return String.format("Import một phần thành công: %d/%d items, %d errors", successCount, totalRows, errorCount);
        }
    }
}

