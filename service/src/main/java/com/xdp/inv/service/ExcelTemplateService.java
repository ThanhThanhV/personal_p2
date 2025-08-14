package com.xdp.inv.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

@Service
@RequiredArgsConstructor
@Slf4j
public class ExcelTemplateService {

    public byte[] createItemImportTemplate() throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Items Import Template");
            
            // Tạo style cho header
            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle dataStyle = createDataStyle(workbook);
            
            // Tạo header
            Row headerRow = sheet.createRow(0);
            String[] headers = {"Code*", "Name*", "Description", "Unit*", "SKU"};
            
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, 20 * 256); // Set column width
            }
            
            // Tạo dữ liệu mẫu
            createSampleData(sheet, dataStyle);
            
            // Tạo validation rules
            createValidationRules(sheet);
            
            // Tạo note
            createNote(sheet);
            
            // Convert to byte array
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            workbook.write(outputStream);
            return outputStream.toByteArray();
        }
    }
    
    private CellStyle createHeaderStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.BLUE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }
    
    private CellStyle createDataStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setAlignment(HorizontalAlignment.LEFT);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }
    
    private void createSampleData(Sheet sheet, CellStyle dataStyle) {
        String[][] sampleData = {
            {"ITM001", "Laptop Dell XPS 13", "Laptop Dell XPS 13 inch", "Cái", "LAP001"},
            {"ITM002", "Mouse Logitech", "Chuột không dây Logitech", "Cái", "MOU001"},
            {"ITM003", "Keyboard Mechanical", "Bàn phím cơ gaming", "Cái", "KEY001"},
            {"ITM004", "Monitor 24 inch", "Màn hình 24 inch Full HD", "Cái", "MON001"},
            {"ITM005", "USB Drive 32GB", "USB 32GB tốc độ cao", "Cái", "USB001"}
        };
        
        for (int i = 0; i < sampleData.length; i++) {
            Row row = sheet.createRow(i + 1);
            for (int j = 0; j < sampleData[i].length; j++) {
                Cell cell = row.createCell(j);
                cell.setCellValue(sampleData[i][j]);
                cell.setCellStyle(dataStyle);
            }
        }
    }
    
    private void createValidationRules(Sheet sheet) {
        // Tạo note về validation
        Row noteRow = sheet.createRow(8);
        Cell noteCell = noteRow.createCell(0);
        noteCell.setCellValue("Lưu ý:");
        
        Row rule1Row = sheet.createRow(9);
        Cell rule1Cell = rule1Row.createCell(0);
        rule1Cell.setCellValue("- Các cột có dấu * là bắt buộc");
        
        Row rule2Row = sheet.createRow(10);
        Cell rule2Cell = rule2Row.createCell(0);
        rule2Cell.setCellValue("- Code phải là duy nhất");
        
        Row rule3Row = sheet.createRow(11);
        Cell rule3Cell = rule3Row.createCell(0);
        rule3Cell.setCellValue("- Xóa dữ liệu mẫu trước khi import");
    }
    
    private void createNote(Sheet sheet) {
        // Tạo note về format
        Row formatRow = sheet.createRow(13);
        Cell formatCell = formatRow.createCell(0);
        formatCell.setCellValue("Format file:");
        
        Row format1Row = sheet.createRow(14);
        Cell format1Cell = format1Row.createCell(0);
        format1Cell.setCellValue("- Hỗ trợ: .xlsx, .xls");
        
        Row format2Row = sheet.createRow(15);
        Cell format2Cell = format2Row.createCell(0);
        format2Cell.setCellValue("- Encoding: UTF-8");
        
        Row format3Row = sheet.createRow(16);
        Cell format3Cell = format3Row.createCell(0);
        format3Cell.setCellValue("- Tối đa: 1000 dòng dữ liệu");
    }
}

