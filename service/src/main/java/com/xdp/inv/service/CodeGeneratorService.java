package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.model.CodeGenerator;
import com.xdp.inv.repository.CodeGeneratorRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class CodeGeneratorService {

    private final CodeGeneratorRepo codeGeneratorRepo;
    
    // Cache để lưu trữ CodeGenerator theo companyId + entity + type
    // Key: companyId_entity_type, Value: CodeGenerator
    private final ConcurrentHashMap<String, CodeGenerator> codeGeneratorCache = new ConcurrentHashMap<>();
    
    // Cache TTL: 5 phút
    private static final long CACHE_TTL_MS = 5 * 60 * 1000;
    private final ConcurrentHashMap<String, Long> cacheTimestamp = new ConcurrentHashMap<>();

    @Transactional
    public CodeGenerator create(RequestContext context, CodeGeneratorRequest request) {
        validatePattern(request.getPattern());

        // Check if code generator with same entity and type already exists
        if (codeGeneratorRepo.findByCompanyIdAndEntityAndType(context.getCompanyId(), request.getEntity(), request.getType()).isPresent()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_already_exists);
        }

        CodeGenerator generator = CodeGenerator.create(context, request.getEntity(), request.getType(), request.getPattern(), request.getMaxSeq());
        generator.setReset(request.getReset());
        generator.setPolicy(request.getPolicy());
        generator.setMinSeqLength(request.getMinSeqLength());

        return codeGeneratorRepo.save(generator);
    }

    @Transactional
    public CodeGenerator update(RequestContext context, Long id, CodeGeneratorRequest request) {
        validatePattern(request.getPattern());

        CodeGenerator generator = getById(context, id);

        // Check if updating to a pattern that already exists
        codeGeneratorRepo.findByCompanyIdAndEntityAndType(context.getCompanyId(), request.getEntity(), request.getType())
                .ifPresent(existing -> {
                    if (!existing.getId().equals(id)) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_already_exists);
                    }
                });

        generator.setEntity(request.getEntity());
        generator.setType(request.getType());
        generator.setPattern(request.getPattern());
        generator.setReset(request.getReset());
        generator.setPolicy(request.getPolicy());
        generator.setMinSeqLength(request.getMinSeqLength());
        generator.setMaxSeq(request.getMaxSeq());

        // Clear cache khi update
        clearCacheByCompany(context.getCompanyId());

        return codeGeneratorRepo.save(generator);
    }

    public CodeGenerator getById(RequestContext context, Long id) {
        return codeGeneratorRepo.findById(id)
                .filter(generator -> generator.getCompanyId().equals(context.getCompanyId()))
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));
    }

    public Page<CodeGenerator> search(RequestContext context, String entity, String type, Pageable pageable) {
        return codeGeneratorRepo.findByCompanyIdAndEntityContainingAndTypeContaining(
                context.getCompanyId(),
                entity != null ? entity : "",
                type != null ? type : "",
                pageable
        );
    }

    @Transactional
    public void delete(RequestContext context, Long id) {
        CodeGenerator generator = getById(context, id);
        
        // Clear cache trước khi delete
        clearCacheByCompany(context.getCompanyId());
        
        codeGeneratorRepo.delete(generator);
    }

    @Transactional
    public void resetSequence(RequestContext context, Long id) {
        CodeGenerator generator = getById(context, id);
        generator.setSeq(1L);
        generator.setLastResetDate(LocalDateTime.now());
        codeGeneratorRepo.save(generator);
    }

    private void validatePattern(String pattern) {
        if (pattern == null || pattern.trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_invalid_code_pattern);
        }

        // Kiểm tra các placeholder bắt buộc
        if (!pattern.contains("{SEQ}")) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_pattern_missing_sequence);
        }

        // Kiểm tra pattern có chứa ký tự không hợp lệ
        Pattern invalidChars = Pattern.compile("[^A-Za-z0-9_{}\\-]");
        Matcher matcher = invalidChars.matcher(pattern);
        if (matcher.find()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_pattern_invalid_chars);
        }
    }

    /**
     * Lấy hoặc tạo mới code generator theo pattern
     */
    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern) {
        String type = pattern != null ? pattern : "DEFAULT";
        String cacheKey = generateCacheKey(context.getCompanyId(), entity, type);
        // Kiểm tra cache trước
        CodeGenerator cachedGenerator = getFromCache(cacheKey);
        if (cachedGenerator != null) {
            return cachedGenerator;
        }
        // Nếu không có trong cache, query từ DB
        CodeGenerator generator = codeGeneratorRepo.findByCompanyIdAndEntityAndType(context.getCompanyId(), entity, type)
                .orElseGet(() -> {
                    CodeGenerator newGenerator = CodeGenerator.create(context, entity, type, pattern, CodeGenerator.DEFAULT_MAX_SEQ);
                    return codeGeneratorRepo.save(newGenerator);
                });
        
        // Lưu vào cache
        putToCache(cacheKey, generator);
        
        return generator;
    }
    
    /**
     * Tạo cache key từ companyId, entity và type
     */
    private String generateCacheKey(Long companyId, String entity, String type) {
        return companyId + "_" + entity + "_" + type;
    }
    
    /**
     * Lấy CodeGenerator từ cache
     */
    private CodeGenerator getFromCache(String cacheKey) {
        Long timestamp = cacheTimestamp.get(cacheKey);
        if (timestamp == null) {
            return null;
        }
        
        // Kiểm tra TTL
        if (System.currentTimeMillis() - timestamp > CACHE_TTL_MS) {
            // Cache đã hết hạn, xóa khỏi cache
            codeGeneratorCache.remove(cacheKey);
            cacheTimestamp.remove(cacheKey);
            return null;
        }
        
        return codeGeneratorCache.get(cacheKey);
    }
    
    /**
     * Lưu CodeGenerator vào cache
     */
    private void putToCache(String cacheKey, CodeGenerator generator) {
        codeGeneratorCache.put(cacheKey, generator);
        cacheTimestamp.put(cacheKey, System.currentTimeMillis());
    }
    
    /**
     * Clear cache cho một company cụ thể
     */
    public void clearCacheByCompany(Long companyId) {
        codeGeneratorCache.entrySet().removeIf(entry -> {
            String key = entry.getKey();
            if (key.startsWith(companyId + "_")) {
                cacheTimestamp.remove(key);
                return true;
            }
            return false;
        });
    }
    
    /**
     * Clear toàn bộ cache
     */
    public void clearAllCache() {
        codeGeneratorCache.clear();
        cacheTimestamp.clear();
    }

    /**
     * Sinh mã theo pattern với các placeholder
     * Pattern có thể chứa:
     * - {YYYY}: năm 4 số
     * - {YY}: năm 2 số
     * - {MM}: tháng
     * - {DD}: ngày
     * - {SEQ}: số sequence tự tăng
     * Và các placeholder khác từ params
     */
    @Transactional
    public String generateCode(RequestContext context, Long generatorId, Map<String, String> params) {
        CodeGenerator generator = getById(context, generatorId);

        // Kiểm tra và reset sequence nếu cần
        checkAndResetSequence(generator);

        // Parse pattern và thay thế các placeholder
        String code = parseLotCodePattern(generator.getPattern(), generator.getSeq(), params);

        // Tăng sequence
        generator.setSeq(generator.getSeq() + 1);

        // Reset sequence nếu vượt quá max
        if (generator.getMaxSeq() != null && generator.getSeq() > generator.getMaxSeq()) {
            generator.setSeq(1L);
            generator.setLastResetDate(LocalDateTime.now());
        }

        // Cập nhật cache nếu có
        String cacheKey = generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getType());
        putToCache(cacheKey, generator);
        
        // Lưu vào DB
        codeGeneratorRepo.save(generator);

        return code;
    }
    
    /**
     * Sinh nhiều mã cùng lúc để tối ưu hóa khi tạo nhiều lot
     * Trả về list các mã đã được sinh
     */
    @Transactional
    public List<String> generateMultipleCodes(RequestContext context, Long generatorId, Map<String, String> params, int count) {
        if (count <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_invalid_code_pattern);
        }
        
        CodeGenerator generator = getById(context, generatorId);
        // Kiểm tra và reset sequence nếu cần
        checkAndResetSequence(generator);
        List<String> codes = new ArrayList<>();
        long startSeq = generator.getSeq();
        
        for (int i = 0; i < count; i++) {
            long currentSeq = startSeq + i;
            
            // Reset sequence nếu vượt quá max
            if (generator.getMaxSeq() != null && currentSeq > generator.getMaxSeq()) {
                currentSeq = 1 + (currentSeq - generator.getMaxSeq() - 1);
            }
            
            String code = parseLotCodePattern(generator.getPattern(), currentSeq, params);
            codes.add(code);
        }
        
        // Cập nhật sequence cuối cùng
        generator.setSeq(startSeq + count);
        
        // Reset sequence nếu vượt quá max
        if (generator.getMaxSeq() != null && generator.getSeq() > generator.getMaxSeq()) {
            generator.setSeq(1L);
            generator.setLastResetDate(LocalDateTime.now());
        }
        
        // Cập nhật cache
        String cacheKey = generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getType());
        putToCache(cacheKey, generator);
        
        // Lưu vào DB
        codeGeneratorRepo.save(generator);
        
        return codes;
    }

    /**
     * Parse pattern và thay thế các placeholder
     */
    private String parseLotCodePattern(String pattern, Long sequence, Map<String, String> params) {
        LocalDateTime now = LocalDateTime.now();

        // Thay thế các placeholder ngày tháng
        String code = pattern
                .replace("{YYYY}", String.format("%04d", now.getYear()))
                .replace("{YY}", String.format("%02d", now.getYear() % 100))
                .replace("{MM}", String.format("%02d", now.getMonthValue()))
                .replace("{DD}", String.format("%02d", now.getDayOfMonth()));

        // Thay thế sequence
        String seqStr = String.format("%06d", sequence);
        code = code.replace("{SEQ}", seqStr);

        // Thay thế các tham số từ map
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (!entry.getKey().equals("PATTERN") && entry.getValue() != null) { // Skip PATTERN key
                    code = code.replace("{" + entry.getKey() + "}", entry.getValue());
                }
            }
        }

        return code;
    }

    /**
     * Kiểm tra và reset sequence nếu cần thiết
     * - Reset khi đổi ngày
     * - Reset khi sequence vượt quá MAX_SEQUENCE
     */
    private void checkAndResetSequence(CodeGenerator generator) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime lastReset = generator.getLastResetDate();

        // Reset sequence nếu đổi ngày
        if (lastReset == null ||
                lastReset.toLocalDate().isBefore(now.toLocalDate())) {
            generator.setSeq(1L);
            generator.setLastResetDate(now);
        }

        // Reset sequence nếu vượt quá MAX_SEQUENCE
        if (generator.getMaxSeq() != null && generator.getSeq() > generator.getMaxSeq()) {
            generator.setSeq(1L);
            generator.setLastResetDate(now);
        }
    }
}
