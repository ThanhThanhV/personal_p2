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
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        CodeGenerator generator = CodeGenerator.create(context, request);
        generator.setReset(request.getReset());
        generator.setPolicy(request.getPolicy());
        generator.setMinSeqLength(request.getMinSeqLength());
        return codeGeneratorRepo.save(generator);
    }

    @Transactional
    public CodeGenerator update(RequestContext context, Long id, CodeGeneratorRequest request) {
        validatePattern(request.getPattern());

        CodeGenerator generator = getById(context, id);
        String oldPattern = generator.getPattern();
        String newPattern = request.getPattern();

        // Check if updating to a pattern that already exists
        codeGeneratorRepo.findByCompanyIdAndEntityAndType(context.getCompanyId(), request.getEntity(), request.getType())
                .ifPresent(existing -> {
                    if (!existing.getId().equals(id)) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_already_exists);
                    }
                });

        generator.update(context, request);

        // Clear cache khi update
        clearCacheByCompany(context.getCompanyId());

        CodeGenerator updatedGenerator = codeGeneratorRepo.save(generator);
        // Nếu pattern thay đổi và đây là base pattern (DEFAULT) với policy per_object, cập nhật tất cả dynamic patterns
        if (!oldPattern.equals(newPattern) && "DEFAULT".equals(generator.getType()) && 
            ApplicationConstants.SequencePolicy.per_object.name().equals(updatedGenerator.getPolicy())) {
            updateAllDynamicPatterns(context, request);
        }
        return updatedGenerator;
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
        if (!pattern.toUpperCase().contains("{SEQ}")) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_pattern_missing_sequence);
        }

        // Kiểm tra pattern có chứa ký tự không hợp lệ
        Pattern invalidChars = Pattern.compile("[^A-Za-z0-9_{}\\-]");
        Matcher matcher = invalidChars.matcher(pattern);
        if (matcher.find()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_pattern_invalid_chars);
        }
    }

    @Transactional
    public void updateSeq(CodeGenerator codeGenerator, Long seq) {
        codeGeneratorRepo.updateSeq(codeGenerator.getCompanyId(), codeGenerator.getId(), seq);
    }

    /**
     * Lấy hoặc tạo mới code generator theo pattern
     */
    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern) {
        String type = "DEFAULT";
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
     * Lấy hoặc tạo mới code generator với dynamic parameters để hỗ trợ sequence riêng
     * Ví dụ: type=A, group=1 sẽ có sequence riêng khác với type=B, group=2
     */
    @Transactional
    public CodeGenerator getOrCreateByPatternWithDynamicKey(RequestContext context, String entity, String pattern, Map<String, Object> dynamicParams) {
        // Kiểm tra base generator có policy per_object không
        CodeGenerator baseGenerator = getOrCreateByPattern(context, entity, pattern);
        if (!ApplicationConstants.SequencePolicy.per_object.name().equals(baseGenerator.getPolicy())) {
            // Nếu không phải per_object, trả về base generator
            return baseGenerator;
        }
        
        String type = "DEFAULT";
        // Tạo dynamic type từ parameters để làm unique key
        String dynamicType = createDynamicType(type, dynamicParams);
        String cacheKey = generateCacheKey(context.getCompanyId(), entity, dynamicType);
        // Kiểm tra cache trước
        CodeGenerator cachedGenerator = getFromCache(cacheKey);
        if (cachedGenerator != null) {
            return cachedGenerator;
        }

        // Nếu không có trong cache, query từ DB
        CodeGenerator generator = codeGeneratorRepo.findByCompanyIdAndEntityAndType(context.getCompanyId(), entity, dynamicType)
                .orElseGet(() -> {
                    // Sử dụng pattern và policy từ base generator
                    String actualPattern = baseGenerator.getPattern();
                    
                    log.info("Creating new CodeGenerator for entity: {}, dynamicType: {}, pattern: {}",
                            entity, dynamicType, actualPattern);

                    CodeGenerator newGenerator = CodeGenerator.create(context, entity, dynamicType, actualPattern, CodeGenerator.DEFAULT_MAX_SEQ);
                    // Copy policy từ base generator
                    newGenerator.setPolicy(baseGenerator.getPolicy());
                    return codeGeneratorRepo.save(newGenerator);
                });

        // Lưu vào cache
        putToCache(cacheKey, generator);

        return generator;
    }

    /**
     * Tạo dynamic type từ parameters để làm unique key cho sequence
     * Ví dụ: DEFAULT_type=A_group=1
     */
    private String createDynamicType(String baseType, Map<String, Object> dynamicParams) {
        if (dynamicParams == null || dynamicParams.isEmpty()) {
            return baseType;
        }
        StringBuilder typeBuilder = new StringBuilder(baseType);
        // Sắp xếp parameters để đảm bảo tính nhất quán
        dynamicParams.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    if (entry.getValue() != null) {
                        typeBuilder.append("_").append(entry.getKey()).append("=").append(entry.getValue());
                    }
                });

        return typeBuilder.toString();
    }

    /**
     * Lấy pattern thực tế cho dynamic generator từ base generator (nếu có)
     */
    private String getActualPatternForDynamicGenerator(RequestContext context, String entity, String fallbackPattern) {
        try {
            // Tìm base generator (type = "DEFAULT")
            Optional<CodeGenerator> baseGenerator = codeGeneratorRepo.findByCompanyIdAndEntityAndType(
                    context.getCompanyId(), entity, "DEFAULT");

            if (baseGenerator.isPresent()) {
                String basePattern = baseGenerator.get().getPattern();
                log.debug("Sử dụng pattern từ base generator: {}", basePattern);
                return basePattern;
            } else {
                log.debug("Không tìm thấy base generator, sử dụng fallback pattern: {}", fallbackPattern);
                return fallbackPattern;
            }
        } catch (Exception e) {
            log.warn("Lỗi khi lấy pattern từ base generator, sử dụng fallback: {}", fallbackPattern, e);
            return fallbackPattern;
        }
    }

    /**
     * Tạo cache key từ companyId, entity và type
     */
    private String generateCacheKey(Long companyId, String entity, String type) {
        return companyId + "_" + entity + "_" + type;
    }

    /**
     * Tạo cache key với dynamic parameters để hỗ trợ sequence riêng cho mỗi combination
     * Ví dụ: companyId_Item_DEFAULT_typeA_groupB
     */
    private String generateDynamicCacheKey(Long companyId, String entity, String type, Map<String, Object> dynamicParams) {
        StringBuilder keyBuilder = new StringBuilder();
        keyBuilder.append(companyId).append("_").append(entity).append("_").append(type);

        if (dynamicParams != null && !dynamicParams.isEmpty()) {
            // Sắp xếp keys để đảm bảo tính nhất quán của cache key
            dynamicParams.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> {
                        if (entry.getValue() != null) {
                            keyBuilder.append("_").append(entry.getKey()).append("=").append(entry.getValue());
                        }
                    });
        }

        return keyBuilder.toString();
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
     * Sinh mã với dynamic parameters để hỗ trợ sequence riêng cho mỗi combination
     * Ví dụ: type=A sẽ có sequence riêng, type=B sẽ có sequence riêng khác
     */
    @Transactional
    public String generateCodeWithDynamicKey(RequestContext context, String entity, String pattern, Map<String, Object> dynamicParams, Map<String, String> codeParams) {
        // Kiểm tra xem có phải policy per_object không
        CodeGenerator baseGenerator = getOrCreateByPattern(context, entity, pattern);
        if (!ApplicationConstants.SequencePolicy.per_object.name().equals(baseGenerator.getPolicy())) {
            // Nếu không phải per_object policy, sử dụng sequence chung từ base generator
            checkAndResetSequence(baseGenerator);
            String code = parseLotCodePattern(baseGenerator.getPattern(), baseGenerator.getSeq(), codeParams);
            // Reset sequence nếu vượt quá max
            if (baseGenerator.getMaxSeq() != null && baseGenerator.getSeq() > baseGenerator.getMaxSeq()) {
                baseGenerator.setSeq(1L);
                baseGenerator.setLastResetDate(LocalDateTime.now());
            }
            // Cập nhật cache
            String cacheKey = generateCacheKey(baseGenerator.getCompanyId(), baseGenerator.getEntity(), baseGenerator.getType());
            baseGenerator.setSeq(baseGenerator.getSeq() + 1);
            putToCache(cacheKey, baseGenerator);
            codeGeneratorRepo.save(baseGenerator);
            return code;
        }
        // Tạo dynamic key parameters (dùng cho sequence riêng)
        Map<String, Object> sequenceKeyParams = extractSequenceKeyParams(dynamicParams);
        // Lấy hoặc tạo generator với dynamic key
        CodeGenerator generator = getOrCreateByPatternWithDynamicKey(context, entity, pattern, sequenceKeyParams);
        // Kiểm tra và reset sequence nếu cần
        checkAndResetSequence(generator);
        // Parse pattern và thay thế các placeholder (sử dụng tất cả params cho pattern)
        String code = parseLotCodePattern(generator.getPattern(), generator.getSeq(), codeParams);
        generator.setSeq(generator.getSeq() + 1);
        // Reset sequence nếu vượt quá max
        if (generator.getMaxSeq() != null && generator.getSeq() > generator.getMaxSeq()) {
            generator.setSeq(generator.getInitSeq());
            generator.setLastResetDate(LocalDateTime.now());
        }

        // Cập nhật cache nếu có
        String cacheKey = generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getType());
        putToCache(cacheKey, generator);

        // Lưu vào DB
        codeGeneratorRepo.save(generator);

        log.debug("Generated code: {} for entity: {}, dynamicType: {}, sequence: {}",
                code, entity, generator.getType(), generator.getSeq() - 1);

        return code;
    }

    /**
     * Trích xuất các parameters dùng để tạo sequence key riêng
     * Có thể customize logic này để quyết định parameters nào sẽ tạo sequence riêng
     */
    private Map<String, Object> extractSequenceKeyParams(Map<String, Object> allParams) {
        if (allParams == null) {
            return Map.of();
        }

        // Ví dụ: chỉ dùng "type" và "group" để tạo sequence riêng
        // Có thể customize theo nhu cầu business
        Map<String, Object> sequenceParams = new HashMap<>();

        // Các key này sẽ tạo sequence riêng
        String[] sequenceKeys = {"type", "group", "origin"};

        for (String key : sequenceKeys) {
            if (allParams.containsKey(key) && allParams.get(key) != null) {
                sequenceParams.put(key, allParams.get(key));
            }
        }

        return sequenceParams;
    }

    /**
     * Cập nhật pattern cho tất cả dynamic code generators khi base pattern thay đổi
     */
    @Transactional
    public void updateAllDynamicPatterns(RequestContext context, CodeGeneratorRequest request) {
        try {
            List<CodeGenerator> dynamicGenerators = codeGeneratorRepo.findByCompanyIdAndEntity(context.getCompanyId(), request.getEntity())
                    .stream()
                    .filter(gen -> !gen.getType().equals("DEFAULT"))
                    .toList();
            log.info("Tìm thấy {} dynamic generators cần cập nhật pattern cho entity: {}",
                    dynamicGenerators.size(), request.getEntity());
            for (CodeGenerator dynamicGen : dynamicGenerators) {
                dynamicGen.update(context, request);
            }
            codeGeneratorRepo.saveAll(dynamicGenerators);
            clearCacheByCompany(context.getCompanyId());
            log.info("Đã cập nhật thành công pattern cho {} dynamic generators", dynamicGenerators.size());
        } catch (Exception e) {
            log.error("Lỗi khi cập nhật dynamic patterns cho entity: {}", request.getEntity(), e);
            throw new BusinessException("Không thể cập nhật dynamic patterns: " + e.getMessage());
        }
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
        if ( generator.getReset().equals(ApplicationConstants.SequenceReset.daily.name())&&(lastReset == null || lastReset.toLocalDate().isBefore(now.toLocalDate()))) {
            generator.setSeq(generator.getInitSeq());
            generator.setLastResetDate(now);
        }
        // Reset sequence nếu vượt quá MAX_SEQUENCE
        if (generator.getMaxSeq() != null && generator.getSeq() > generator.getMaxSeq()) {
            generator.setSeq(generator.getInitSeq());
            generator.setLastResetDate(now);
        }
    }
}
