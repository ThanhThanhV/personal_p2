package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.backup.CompanyBackupService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.MessageContext;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.lingala.zip4j.exception.ZipException;
import org.springframework.core.io.InputStreamResource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/migrate-data/company-backup")
@RequiredArgsConstructor
@Slf4j
public class CompanyBackupMigrationController {
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi");
    private static final DateTimeFormatter BACKUP_DATE = DateTimeFormatter.ofPattern("ddMMyyyy_HHmmss");
    private final CompanyBackupService service;

    @PostMapping(value = "/export", produces = "application/zip")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tải ZIP chứa file INSERT cho từng bảng của công ty",
            description = "Gửi CID nguồn ở header. targetCid tùy chọn đổi CID trong ZIP. Key là mật khẩu ZIP."
                    + " Tên file gồm schema, thời điểm backup theo giờ Việt Nam và CID ở cuối.")
    public ResponseEntity<?> export(@RequestHeader("cid") long cid, @RequestParam String key,
                                    @RequestParam(required = false) Long targetCid) {
        if (!MigrationKeyPolicy.isAllowed(key)) {
            return error(HttpStatus.FORBIDDEN, "COMPANY_BACKUP_KEY_INVALID", "Key migrate không hợp lệ.");
        }
        try {
            String backupTime = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).format(BACKUP_DATE);
            Path archive = service.exportCompany(cid, targetCid, key);
            long length = Files.size(archive);
            InputStreamResource body = new InputStreamResource(new FilterInputStream(Files.newInputStream(archive)) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        Files.deleteIfExists(archive);
                    }
                }
            });
            long backupCid = targetCid == null ? cid : targetCid;
            String filename = "scm_inv_service_" + backupTime + "_" + backupCid + ".zip";
            ContentDisposition disposition = ContentDisposition.attachment().filename(filename).build();
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
                    .contentLength(length)
                    .cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .body(body);
        } catch (IllegalArgumentException failure) {
            return error(HttpStatus.BAD_REQUEST, "COMPANY_BACKUP_EXPORT_INVALID", failure.getMessage());
        } catch (IOException | UncheckedIOException | DataAccessException failure) {
            log.error("Company backup export failed for cid={}", cid, failure);
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "COMPANY_BACKUP_EXPORT_FAILED",
                    "Không tạo được file backup.");
        }
    }

    @PostMapping(value = "/restore", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ActionMapping(action = ApplicationPermission.DELETE)
    @Operation(summary = "Thay dữ liệu của CID bằng file ZIP backup",
            description = "Gửi CID đích ở header và key của file ZIP. Mặc định chạy thử và hoàn tác."
                    + " Gửi check=false để ghi thật sau khi kiểm tra file."
                    + " Không so sánh hoặc tạo index từ ZIP; giữ nguyên index và ràng buộc ở DB đích.")
    public ResponseEntity<?> restore(@RequestHeader("cid") long cid, @RequestParam String key,
                                     @RequestParam("file") MultipartFile file,
                                     @RequestParam(defaultValue = "true") boolean check) {
        if (!MigrationKeyPolicy.isAllowed(key)) {
            return error(HttpStatus.FORBIDDEN, "COMPANY_BACKUP_KEY_INVALID", "Key migrate không hợp lệ.");
        }
        if (file.isEmpty()) {
            return error(HttpStatus.BAD_REQUEST, "COMPANY_BACKUP_FILE_EMPTY", "Chưa chọn file ZIP backup.");
        }
        try (InputStream input = file.getInputStream()) {
            Map<String, Object> result = service.restoreCompany(cid, input, key, check);
            String messageKey = check ? "company_backup.check.passed" : "company_backup.restore.applied";
            Object[] messageArgs = {result.get("totalRows").toString(), result.get("totalTables").toString(),
                    Long.toString(cid)};
            String message = MessageContext.getMessage(messageKey, messageArgs, VIETNAMESE);
            return ResponseEntity.ok(Map.of("code", "0", "success", true, "message", message, "data", result));
        } catch (IllegalArgumentException failure) {
            return error(HttpStatus.BAD_REQUEST, "COMPANY_BACKUP_RESTORE_INVALID", failure.getMessage());
        } catch (ZipException failure) {
            if (failure.getType() == ZipException.Type.WRONG_PASSWORD) {
                return error(HttpStatus.BAD_REQUEST, "COMPANY_BACKUP_ZIP_PASSWORD_INVALID",
                        MessageContext.getMessage("company_backup.zip.password_invalid", VIETNAMESE));
            }
            return error(HttpStatus.BAD_REQUEST, "COMPANY_BACKUP_FILE_INVALID",
                    MessageContext.getMessage("company_backup.zip.invalid", VIETNAMESE));
        } catch (IOException failure) {
            log.warn("Company backup file could not be read for cid={}", cid, failure);
            return error(HttpStatus.BAD_REQUEST, "COMPANY_BACKUP_FILE_INVALID",
                    MessageContext.getMessage("company_backup.zip.invalid", VIETNAMESE));
        } catch (DataAccessException failure) {
            log.error("Company backup restore failed for cid={}", cid, failure);
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "COMPANY_BACKUP_RESTORE_FAILED",
                    "Cơ sở dữ liệu không hoàn tất restore. Xem log dịch vụ để đối soát.");
        }
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("code", code, "success", false, "message", message));
    }
}
