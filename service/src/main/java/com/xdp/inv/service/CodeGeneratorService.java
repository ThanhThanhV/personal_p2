package com.xdp.inv.service;

import com.xdp.inv.cache.CodeGeneratorCacheService;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.model.CodeGenerator;
import com.xdp.inv.repository.CodeGeneratorRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class CodeGeneratorService {

    private final CodeGeneratorRepo codeGeneratorRepo;
    private final CodeGeneratorCacheService cacheService;



    @Transactional
    public CodeGenerator create(RequestContext context, CodeGeneratorRequest request) {
        validatePattern(request.getPattern());

        // Check if base generator with same entity and type already exists (code = null)
        if (codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(context.getCompanyId(), request.getEntity(), request.getType(), null).isPresent()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_already_exists);
        }
        CodeGenerator generator = CodeGenerator.create(context, request);
        generator.setCode("base");
        generator.setReset(request.getReset());
        generator.setPolicy(request.getPolicy());
        generator.setMinSeqLength(request.getMinSeqLength());
        generator.setCode(null); // Base generator có code = null
        CodeGenerator savedGenerator = codeGeneratorRepo.save(generator);
        
        // Cache the newly created generator
        String cacheKey = cacheService.generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getType());
        cacheService.putToCache(cacheKey, savedGenerator);
        
        return savedGenerator;
    }




    @Transactional
    public CodeGenerator update(RequestContext context, Long id, CodeGeneratorRequest request) {
        validatePattern(request.getPattern());

        CodeGenerator generator = getById(context, id);
        String oldPattern = generator.getPattern();
        String newPattern = request.getPattern();

        // Check if updating to a pattern that already exists (base generator với code = null)
        codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(context.getCompanyId(), request.getEntity(), request.getType(), null)
                .ifPresent(existing -> {
                    if (!existing.getId().equals(id)) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_already_exists);
                    }
                });

        generator.update(context, request);

        CodeGenerator updatedGenerator = codeGeneratorRepo.save(generator);
        
        // Update cache with new generator data
        String cacheKey = cacheService.generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getType());
        cacheService.putToCache(cacheKey, updatedGenerator);
        // Nếu pattern thay đổi và đây là base generator (code = null) với policy per_object, cập nhật tất cả dynamic patterns
        if (!oldPattern.equals(newPattern) && generator.getCode() == null &&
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
        
        // Reset sequence in Redis first
        Long initSeq = generator.getInitSeq() != null ? generator.getInitSeq() : 1L;
        cacheService.setSequence(generator.getCompanyId(), generator.getEntity(), generator.getCode(), initSeq);
        
        // Update generator object
        generator.setSeq(initSeq);
        generator.setLastResetDate(LocalDateTime.now());
        
        // Update cache
        String cacheKey = cacheService.generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getCode());
        cacheService.putToCache(cacheKey, generator);
        
        // Note: Skip DB save to avoid optimistic locking conflicts
        // Sequence is managed by Redis, DB sync can be done periodically if needed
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


    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern) {
        String type = "DEFAULT";
        String cacheKey = generateCacheKey(context.getCompanyId(), entity, type);
        // Kiểm tra cache trước
        CodeGenerator cachedGenerator = getFromCache(cacheKey);
        if (cachedGenerator != null) {
            return cachedGenerator;
        }
        // Nếu không có trong cache, query từ DB (base generator có code = null)
        CodeGenerator generator = codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(context.getCompanyId(), entity, type, null)
                .orElseGet(() -> {
                    CodeGenerator newGenerator = CodeGenerator.create(context,"base", entity, type, pattern,
                            ApplicationConstants.SequencePolicy.common.name(), CodeGenerator.DEFAULT_MAX_SEQ);
                    newGenerator.setCode(null); // Base generator có code = null
                    return codeGeneratorRepo.save(newGenerator);
                });

        // Lưu vào cache
        putToCache(cacheKey, generator);

        return generator;
    }

    /**
     * Lấy hoặc tạo mới code generator theo pattern
     */
    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern, String policy) {
        String type = "DEFAULT";
        String cacheKey = generateCacheKey(context.getCompanyId(), entity, type);
        // Kiểm tra cache trước
        CodeGenerator cachedGenerator = getFromCache(cacheKey);
        if (cachedGenerator != null) {
            return cachedGenerator;
        }
        // Nếu không có trong cache, query từ DB (base generator có code = null)
        CodeGenerator generator = codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(context.getCompanyId(), entity, type, "base")
                .orElseGet(() -> {
                    CodeGenerator newGenerator = CodeGenerator.create(context, entity, type, pattern, policy, CodeGenerator.DEFAULT_MAX_SEQ);
                    newGenerator.setCode(null); // Base generator có code = null
                    return codeGeneratorRepo.save(newGenerator);
                });

        // Lưu vào cache
        putToCache(cacheKey, generator);

        return generator;
    }


    /**
     * Lấy pattern thực tế cho dynamic generator từ base generator (nếu có)
     * @deprecated Utility method - có thể sử dụng trong tương lai
     */
    @Deprecated
    @SuppressWarnings("unused")
    private String getActualPatternForDynamicGenerator(RequestContext context, String entity, String fallbackPattern) {
        try {
            // Tìm base generator (type = "DEFAULT" và code = null)
            Optional<CodeGenerator> baseGenerator = codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(
                    context.getCompanyId(), entity, "DEFAULT", null);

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
     * Tạo cache key từ companyId, entity và type sử dụng cache service
     */
    private String generateCacheKey(Long companyId, String entity, String type) {
        return cacheService.generateCacheKey(companyId, entity, type);
    }



    /**
     * Lấy CodeGenerator từ cache sử dụng Redis
     */
    private CodeGenerator getFromCache(String cacheKey) {
        return cacheService.getFromCache(cacheKey);
    }

    /**
     * Lưu CodeGenerator vào cache sử dụng Redis
     */
    private void putToCache(String cacheKey, CodeGenerator generator) {
        cacheService.putToCache(cacheKey, generator);
    }

    /**
     * Clear cache cho một company cụ thể sử dụng Redis
     */
    public void clearCacheByCompany(Long companyId) {
        cacheService.clearCacheByCompany(companyId);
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
    public String generateCode(RequestContext context, CodeGenerator generator, Map<String, String> params) {
        // Reset sequence if needed using Redis
        resetSequenceIfNeeded(generator);
        // Use Redis atomic increment for sequence
        long currentSeq = cacheService.incrementSequence(
            generator.getCompanyId(), 
            generator.getEntity(), 
            generator.getCode()
        );
        
        // Handle max sequence reset
        if (generator.getMaxSeq() != null && currentSeq > generator.getMaxSeq()) {
            long initSeq = generator.getInitSeq() != null ? generator.getInitSeq() : 1L;
            cacheService.setSequence(generator.getCompanyId(), generator.getEntity(), generator.getCode(), initSeq);
            currentSeq = initSeq;
            generator.setLastResetDate(LocalDateTime.now());
        }
        
        // Generate code with current sequence
        String code = parseCodePattern(generator.getPattern(), currentSeq, params);
        
        // Update generator sequence in DB (async or periodic sync)
        generator.setSeq(currentSeq);
        
        // Update cache
        String cacheKey = cacheService.generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getCode());
        cacheService.putToCache(cacheKey, generator);
        
        // Note: Skip DB save to avoid optimistic locking conflicts
        // Sequence is managed by Redis, DB sync can be done periodically if needed

        log.debug("Generated code: {} with sequence: {} for entity: {}", code, currentSeq, generator.getEntity());
        return code;
    }

    /**
     * Reset sequence if needed using Redis cache service
     */
    private void resetSequenceIfNeeded(CodeGenerator generator) {
        cacheService.resetSequenceIfNeeded(
            generator.getCompanyId(),
            generator.getEntity(), 
            generator.getCode(),
            generator.getReset(),
            generator.getMaxSeq(),
            generator.getInitSeq()
        );
    }

    /**
     * Sinh mã với dynamic parameters theo policy
     * - Policy = common: Sử dụng base generator với sequence chung
     * - Policy = per_object: Tạo generator riêng cho mỗi combination với sequence riêng
     */
    @Transactional
    public String generateCodeWithDynamicKey(RequestContext context, CodeGenerator baseGenerator,
                                             Map<String, Object> dynamicParams, Map<String, String> codeParams) {
        if (ApplicationConstants.SequencePolicy.per_object.name().equals(baseGenerator.getPolicy())) {
            // Policy per_object: Tạo sequence riêng cho mỗi combination
            return generateCodeWithSeparateSequence(context, baseGenerator, dynamicParams, codeParams);
        } else {
            // Policy common: Sử dụng sequence chung
            return generateCodeWithCommonSequence(baseGenerator, codeParams);
        }
    }

    /**
     * Sinh mã với sequence chung (Policy = common)
     */
    private String generateCodeWithCommonSequence(CodeGenerator baseGenerator, Map<String, String> codeParams) {
        // Reset sequence if needed using Redis
        resetSequenceIfNeeded(baseGenerator);
        
        // Use Redis atomic increment for sequence
        long currentSeq = cacheService.incrementSequence(
            baseGenerator.getCompanyId(), 
            baseGenerator.getEntity(), 
            baseGenerator.getCode()
        );
        
        // Handle max sequence reset
        if (baseGenerator.getMaxSeq() != null && currentSeq > baseGenerator.getMaxSeq()) {
            long initSeq = baseGenerator.getInitSeq() != null ? baseGenerator.getInitSeq() : 1L;
            cacheService.setSequence(baseGenerator.getCompanyId(), baseGenerator.getEntity(), baseGenerator.getCode(), initSeq);
            currentSeq = initSeq;
            baseGenerator.setLastResetDate(LocalDateTime.now());
        }
        
        // Generate code with current sequence
        String code = parseCodePattern(baseGenerator.getPattern(), currentSeq, codeParams);
        
        // Update generator sequence in memory for cache
        baseGenerator.setSeq(currentSeq);
        
        // Update cache
        String cacheKey = generateCacheKey(baseGenerator.getCompanyId(), baseGenerator.getEntity(), baseGenerator.getCode());
        putToCache(cacheKey, baseGenerator);
        
        // Note: Skip DB save to avoid optimistic locking conflicts
        // Sequence is managed by Redis, DB sync can be done periodically if needed

        log.debug("Generated code with common sequence: {} for entity: {}, sequence: {}",
                code, baseGenerator.getEntity(), currentSeq);

        return code;
    }

    /**
     * Sinh mã với sequence riêng (Policy = per_object)
     */
    private String generateCodeWithSeparateSequence(RequestContext context, CodeGenerator baseGenerator,
                                                    Map<String, Object> dynamicParams, Map<String, String> codeParams) {

        // Tạo dynamic key từ parameters (sử dụng code field)
        String dynamicKey = createDynamicKey(dynamicParams);

        // Lấy hoặc tạo generator riêng cho combination này
        CodeGenerator dynamicGenerator = getOrCreateDynamicGenerator(context, baseGenerator, dynamicKey);

        // Reset sequence if needed using Redis
        resetSequenceIfNeeded(dynamicGenerator);
        
        // Use Redis atomic increment for sequence
        long currentSeq = cacheService.incrementSequence(
            dynamicGenerator.getCompanyId(), 
            dynamicGenerator.getEntity(), 
            dynamicGenerator.getCode()
        );
        
        // Handle max sequence reset
        if (dynamicGenerator.getMaxSeq() != null && currentSeq > dynamicGenerator.getMaxSeq()) {
            long initSeq = dynamicGenerator.getInitSeq() != null ? dynamicGenerator.getInitSeq() : 1L;
            cacheService.setSequence(dynamicGenerator.getCompanyId(), dynamicGenerator.getEntity(), dynamicGenerator.getCode(), initSeq);
            currentSeq = initSeq;
            dynamicGenerator.setLastResetDate(LocalDateTime.now());
        }
        
        // Generate code with current sequence
        String code = parseCodePattern(dynamicGenerator.getPattern(), currentSeq, codeParams);
        
        // Update generator sequence in memory for cache
        dynamicGenerator.setSeq(currentSeq);
        
        // Update cache
        String cacheKey = generateCacheKey(dynamicGenerator.getCompanyId(), dynamicGenerator.getEntity(), dynamicGenerator.getCode());
        putToCache(cacheKey, dynamicGenerator);
        
        // Note: Skip DB save to avoid optimistic locking conflicts
        // Sequence is managed by Redis, DB sync can be done periodically if needed

        log.debug("Generated code with separate sequence: {} for entity: {}, dynamicKey: {}, sequence: {}",
                code, baseGenerator.getEntity(), dynamicKey, currentSeq);

        return code;
    }

    /**
     * Tạo dynamic key từ parameters để làm unique identifier
     * Sử dụng cho field 'code' trong database
     */
    private String createDynamicKey(Map<String, Object> dynamicParams) {
        if (dynamicParams == null || dynamicParams.isEmpty()) {
            return null; // Base generator có code = null
        }

        StringBuilder keyBuilder = new StringBuilder();

        // Sắp xếp parameters để đảm bảo tính nhất quán
        dynamicParams.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    if (entry.getValue() != null) {
                        if (keyBuilder.length() > 0) {
                            keyBuilder.append("_");
                        }
                        keyBuilder.append(entry.getKey()).append("=").append(entry.getValue());
                    }
                });

        return keyBuilder.length() > 0 ? keyBuilder.toString() : null;
    }

    /**
     * Lấy hoặc tạo dynamic generator cho một combination cụ thể
     */
    private CodeGenerator getOrCreateDynamicGenerator(RequestContext context, CodeGenerator baseGenerator, String dynamicKey) {
        String cacheKey = generateCacheKey(baseGenerator.getCompanyId(), baseGenerator.getEntity(), dynamicKey);

        // Kiểm tra cache trước
        CodeGenerator cachedGenerator = getFromCache(cacheKey);
        if (cachedGenerator != null) {
            return cachedGenerator;
        }
        // Tìm trong DB theo code field
        Optional<CodeGenerator> existingGenerator = codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(
                baseGenerator.getCompanyId(), baseGenerator.getEntity(), "DEFAULT", dynamicKey);

        if (existingGenerator.isPresent()) {
            CodeGenerator generator = existingGenerator.get();
            putToCache(cacheKey, generator);
            return generator;
        }
        // Tạo mới nếu chưa có
        CodeGenerator newGenerator = CodeGenerator.create(context,dynamicKey, baseGenerator.getEntity(), "DEFAULT",
                baseGenerator.getPattern(), baseGenerator.getMaxSeq());
        newGenerator.setCode(dynamicKey); // Sử dụng code field để store dynamic key
        newGenerator.setPolicy(baseGenerator.getPolicy());
        newGenerator.setReset(baseGenerator.getReset());
        newGenerator.setMinSeqLength(baseGenerator.getMinSeqLength());

        CodeGenerator savedGenerator = codeGeneratorRepo.save(newGenerator);
        putToCache(cacheKey, savedGenerator);

        log.info("Created new dynamic generator for entity: {}, dynamicKey: {}",
                baseGenerator.getEntity(), dynamicKey);

        return savedGenerator;
    }

    /**
     * Trích xuất các parameters dùng để tạo sequence key riêng
     * Có thể customize logic này để quyết định parameters nào sẽ tạo sequence riêng
     * @deprecated Utility method - có thể sử dụng trong tương lai
     */
    @Deprecated
    @SuppressWarnings("unused")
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
                    .filter(gen -> gen.getCode() != null) // Dynamic generators có code != null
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
     * Sinh nhiều mã cùng lúc để tối ưu hóa khi tạo nhiều
     * Trả về list các mã đã được sinh
     * Uses Redis cache for sequence management
     */
    @Transactional
    public List<String> generateMultipleCodes(RequestContext context, CodeGenerator generator, Map<String, String> params, int count) {
        if (count <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_invalid_code_pattern);
        }
        List<String> codes = new ArrayList<>();
        // Reset sequence if needed using Redis
        resetSequenceIfNeeded(generator);
        // Use Redis batch increment for better performance
        long startSeq = cacheService.batchIncrementSequence(
            generator.getCompanyId(), 
            generator.getEntity(), 
            generator.getCode(), 
            count
        );
        
        for (int i = 0; i < count; i++) {
            long currentSeq = startSeq + i;

            // Handle max sequence reset
            if (generator.getMaxSeq() != null && currentSeq > generator.getMaxSeq()) {
                // Reset sequence in Redis
                long initSeq = generator.getInitSeq() != null ? generator.getInitSeq() : 1L;
                cacheService.setSequence(generator.getCompanyId(), generator.getEntity(), generator.getCode(), initSeq);
                
                // Recalculate batch from reset point
                startSeq = cacheService.batchIncrementSequence(
                    generator.getCompanyId(), 
                    generator.getEntity(), 
                    generator.getCode(), 
                    count - i
                );
                currentSeq = startSeq;
                generator.setLastResetDate(LocalDateTime.now());
            }

            String code = parseCodePattern(generator.getPattern(), currentSeq, params);
            codes.add(code);
        }

        // Update generator sequence in memory for cache consistency
        generator.setSeq(startSeq + count);
        
        // Update cache with latest generator state
        String cacheKey = cacheService.generateCacheKey(generator.getCompanyId(), generator.getEntity(), generator.getCode());
        cacheService.putToCache(cacheKey, generator);

        // Note: Skip DB save to avoid optimistic locking conflicts
        // Sequence is managed by Redis, DB sync can be done periodically if needed

        log.debug("Generated {} codes using Redis cache for generator: {}:{}", 
                codes.size(), generator.getEntity(), generator.getCode());
        
        return codes;
    }

    /**
     * Sinh nhiều mã với parameters khác nhau cho mỗi item (batch generation)
     * Mỗi item có thể có dynamic params khác nhau (type, group...) -> sequence riêng
     * 
     * @param context Request context
     * @param baseGenerator Base generator configuration
     * @param itemParamsList List các parameters cho từng item
     * @return List các mã đã được sinh theo thứ tự
     */
    @Transactional
    public List<String> generateMultipleCodesWithDynamicParams(RequestContext context, CodeGenerator baseGenerator, 
                                                              List<Map<String, Object>> itemParamsList) {
        if (itemParamsList == null || itemParamsList.isEmpty()) {
            return new ArrayList<>();
        }

        List<String> codes = new ArrayList<>();
        
        if (ApplicationConstants.SequencePolicy.per_object.name().equals(baseGenerator.getPolicy())) {
            // Policy per_object: Nhóm theo dynamic key để tối ưu batch
            codes = generateCodesWithSeparateSequences(context, baseGenerator, itemParamsList);
        } else {
            // Policy common: Sử dụng sequence chung
            codes = generateCodesWithCommonSequence(context, baseGenerator, itemParamsList);
        }

        log.debug("Generated {} codes for entity: {}, policy: {}", 
                codes.size(), baseGenerator.getEntity(), baseGenerator.getPolicy());

        return codes;
    }

    /**
     * Sinh codes với policy common - sử dụng sequence chung cho tất cả
     */
    private List<String> generateCodesWithCommonSequence(RequestContext context, CodeGenerator baseGenerator,
                                                        List<Map<String, Object>> itemParamsList) {
        List<String> codes = new ArrayList<>();
        
        // Reset sequence if needed using Redis
        resetSequenceIfNeeded(baseGenerator);
        
        // Use Redis batch increment for better performance
        long startSeq = cacheService.batchIncrementSequence(
            baseGenerator.getCompanyId(), 
            baseGenerator.getEntity(), 
            baseGenerator.getCode(), 
            itemParamsList.size()
        );
        
        for (int i = 0; i < itemParamsList.size(); i++) {
            Map<String, Object> itemParams = itemParamsList.get(i);
            Map<String, String> codeParams = convertToCodeParams(itemParams);
            
            long currentSeq = startSeq + i;
            
            // Handle max sequence reset (check only once for batch)
            if (baseGenerator.getMaxSeq() != null && currentSeq > baseGenerator.getMaxSeq()) {
                // Reset and recalculate for remaining items
                long initSeq = baseGenerator.getInitSeq() != null ? baseGenerator.getInitSeq() : 1L;
                cacheService.setSequence(baseGenerator.getCompanyId(), baseGenerator.getEntity(), baseGenerator.getCode(), initSeq);
                
                // Recalculate batch from reset point
                startSeq = cacheService.batchIncrementSequence(
                    baseGenerator.getCompanyId(), 
                    baseGenerator.getEntity(), 
                    baseGenerator.getCode(), 
                    itemParamsList.size() - i
                );
                currentSeq = startSeq;
                baseGenerator.setLastResetDate(LocalDateTime.now());
            }
            
            String code = parseCodePattern(baseGenerator.getPattern(), currentSeq, codeParams);
            codes.add(code);
        }
        
        // Update generator sequence in memory for cache
        baseGenerator.setSeq(startSeq + itemParamsList.size());
        
        // Update cache
        String cacheKey = generateCacheKey(baseGenerator.getCompanyId(), baseGenerator.getEntity(), baseGenerator.getCode());
        putToCache(cacheKey, baseGenerator);
        
        // Note: Skip DB save to avoid optimistic locking conflicts
        // Sequence is managed by Redis, DB sync can be done periodically if needed
        
        return codes;
    }

    /**
     * Sinh codes với policy per_object - nhóm theo dynamic key để tối ưu
     */
    private List<String> generateCodesWithSeparateSequences(RequestContext context, CodeGenerator baseGenerator,
                                                           List<Map<String, Object>> itemParamsList) {
        List<String> codes = new ArrayList<>();
        
        // Nhóm items theo dynamic key để batch process
        Map<String, List<ItemWithIndex>> groupedItems = groupItemsByDynamicKey(itemParamsList);
        
        // Process từng nhóm
        for (Map.Entry<String, List<ItemWithIndex>> entry : groupedItems.entrySet()) {
            String dynamicKey = entry.getKey();
            List<ItemWithIndex> items = entry.getValue();
            
            // Lấy hoặc tạo generator cho dynamic key này
            CodeGenerator dynamicGenerator = getOrCreateDynamicGenerator(context, baseGenerator, dynamicKey);
            
            // Reset sequence if needed using Redis
            resetSequenceIfNeeded(dynamicGenerator);
            
            // Use Redis batch increment for better performance
            long startSeq = cacheService.batchIncrementSequence(
                dynamicGenerator.getCompanyId(), 
                dynamicGenerator.getEntity(), 
                dynamicGenerator.getCode(), 
                items.size()
            );
            
            // Generate codes cho nhóm này
            for (int i = 0; i < items.size(); i++) {
                ItemWithIndex item = items.get(i);
                Map<String, String> codeParams = convertToCodeParams(item.params);
                
                long currentSeq = startSeq + i;
                
                // Handle max sequence reset (check only once for batch)
                if (dynamicGenerator.getMaxSeq() != null && currentSeq > dynamicGenerator.getMaxSeq()) {
                    // Reset and recalculate for remaining items
                    long initSeq = dynamicGenerator.getInitSeq() != null ? dynamicGenerator.getInitSeq() : 1L;
                    cacheService.setSequence(dynamicGenerator.getCompanyId(), dynamicGenerator.getEntity(), dynamicGenerator.getCode(), initSeq);
                    
                    // Recalculate batch from reset point
                    startSeq = cacheService.batchIncrementSequence(
                        dynamicGenerator.getCompanyId(), 
                        dynamicGenerator.getEntity(), 
                        dynamicGenerator.getCode(), 
                        items.size() - i
                    );
                    currentSeq = startSeq;
                    dynamicGenerator.setLastResetDate(LocalDateTime.now());
                }
                
                String code = parseCodePattern(dynamicGenerator.getPattern(), currentSeq, codeParams);
                
                // Lưu code vào đúng vị trí trong result list
                while (codes.size() <= item.originalIndex) {
                    codes.add(null);
                }
                codes.set(item.originalIndex, code);
            }
            
            // Update generator sequence in memory for cache
            dynamicGenerator.setSeq(startSeq + items.size());
            
            // Update cache
            String cacheKey = generateCacheKey(dynamicGenerator.getCompanyId(), dynamicGenerator.getEntity(), dynamicGenerator.getCode());
            putToCache(cacheKey, dynamicGenerator);
            
            // Note: Skip DB save to avoid optimistic locking conflicts
            // Sequence is managed by Redis, DB sync can be done periodically if needed
        }
        
        return codes;
    }

    /**
     * Nhóm items theo dynamic key để batch process
     */
    private Map<String, List<ItemWithIndex>> groupItemsByDynamicKey(List<Map<String, Object>> itemParamsList) {
        Map<String, List<ItemWithIndex>> grouped = new LinkedHashMap<>();
        
        for (int i = 0; i < itemParamsList.size(); i++) {
            Map<String, Object> itemParams = itemParamsList.get(i);
            String dynamicKey = createDynamicKey(itemParams);
            
            grouped.computeIfAbsent(dynamicKey, k -> new ArrayList<>())
                   .add(new ItemWithIndex(i, itemParams));
        }
        
        return grouped;
    }

    /**
     * Convert Object params to String params cho pattern replacement
     */
    private Map<String, String> convertToCodeParams(Map<String, Object> params) {
        Map<String, String> codeParams = new HashMap<>();
        
        if (params != null) {
            params.forEach((key, value) -> {
                if (value instanceof com.xdp.inv.model.Category) {
                    codeParams.put(key.toUpperCase(), ((com.xdp.inv.model.Category) value).getCode());
                } else if (value != null) {
                    codeParams.put(key.toUpperCase(), value.toString());
                }
            });
        }
        
        return codeParams;
    }

    /**
     * Helper class để track original index khi group items
     */
    private static class ItemWithIndex {
        final int originalIndex;
        final Map<String, Object> params;
        
        ItemWithIndex(int originalIndex, Map<String, Object> params) {
            this.originalIndex = originalIndex;
            this.params = params;
        }
    }

    /**
     * Parse pattern và thay thế các placeholder
     */
    private String parseCodePattern(String pattern, Long sequence, Map<String, String> params) {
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
     * Sync sequence từ Redis về database (optional - có thể chạy periodic)
     * Chỉ sync khi cần thiết để tránh optimistic locking conflicts
     */
    public void syncSequenceToDatabase(Long companyId, String entity, String code) {
        try {
            long redisSequence = cacheService.getCurrentSequence(companyId, entity, code);
            if (redisSequence > 0) {
                Long generatorId = getGeneratorIdByKey(companyId, entity, code);
                if (generatorId != null) {
                    // Use native query để bypass optimistic locking
                    codeGeneratorRepo.updateSeq(companyId, generatorId, redisSequence);
                    log.debug("Synced sequence to DB: {}:{}:{} = {}", companyId, entity, code, redisSequence);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to sync sequence to DB for {}:{}:{}", companyId, entity, code, e);
        }
    }
    
    /**
     * Sync tất cả sequences từ Redis về DB
     * Sử dụng khi shutdown hoặc periodic sync
     */
    public void syncAllSequencesToDatabase() {
        try {
            log.info("Starting sync all sequences from Redis to Database...");
            
            // Lấy tất cả CodeGenerators từ DB
            List<CodeGenerator> allGenerators = codeGeneratorRepo.findAll();
            int syncedCount = 0;
            int totalCount = allGenerators.size();
            
            for (CodeGenerator generator : allGenerators) {
                try {
                    syncSequenceToDatabase(generator.getCompanyId(), generator.getEntity(), generator.getCode());
                    syncedCount++;
                } catch (Exception e) {
                    log.warn("Failed to sync generator {}: {}", generator.getId(), e.getMessage());
                }
            }
            
            log.info("Completed sync sequences: {}/{} generators synced successfully", syncedCount, totalCount);
        } catch (Exception e) {
            log.error("Failed to sync all sequences to database", e);
        }
    }
    
    /**
     * Shutdown hook để sync sequences khi application stop
     * Đảm bảo data consistency khi restart
     */
    @PreDestroy
    public void onShutdown() {
        log.info("Application shutting down, syncing all sequences from Redis to Database...");
        try {
            syncAllSequencesToDatabase();
            log.info("Shutdown sequence sync completed successfully");
        } catch (Exception e) {
            log.error("Failed to sync sequences during shutdown", e);
        }
    }
    
    /**
     * Scheduled task để sync sequences periodic (chạy mỗi 30 phút)
     * Có thể disable bằng cách comment @Scheduled annotation
     */
    @Scheduled(fixedRate = 30 * 60 * 1000) // 30 minutes
    public void scheduledSequenceSync() {
        try {
            log.debug("Running scheduled sequence sync...");
            syncAllSequencesToDatabase();
        } catch (Exception e) {
            log.warn("Scheduled sequence sync failed", e);
        }
    }
    
    /**
     * Helper method để lấy generator ID
     */
    private Long getGeneratorIdByKey(Long companyId, String entity, String code) {
        return codeGeneratorRepo.findByCompanyIdAndEntityAndTypeAndCode(companyId, entity, "DEFAULT", code)
            .map(CodeGenerator::getId)
            .orElse(null);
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
        if (generator.getReset() != null && generator.getReset().equals(ApplicationConstants.SequenceReset.daily.name()) && (lastReset == null || lastReset.toLocalDate().isBefore(now.toLocalDate()))) {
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
