package com.xdp.inv.service;

import com.xdp.inv.cache.CodeGeneratorCacheService;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.utils.PatternUtils;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fixed CodeGeneratorService with clear field semantics
 * No more confusion between code, type, pattern fields
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CodeGeneratorService {

    private final CodeGeneratorRepo generatorRepo;
    private final CodeGeneratorCacheService cacheService;
    private final PatternUtils patternProcessor;
    
    // Default patterns for auto-creation
    private static final Map<String, String> DEFAULT_PATTERNS = Map.of(
        "Item", "{TYPE}-{GROUP}-{SEQ}",
        "Lot", "{YYYY}{MM}{DD}_{SEQ}",
        "Header", "{YYYY}-{MM}-{DD}-{SEQ}",
        "Transaction", "TXN-{YYYY}{MM}{DD}-{SEQ}",
        "Invoice", "INV-{YYYY}{MM}{DD}-{SEQ}",
        "Receipt", "RCP-{YYYY}{MM}{DD}-{SEQ}"
    );

    // =============== CRUD Operations ===============
    
    /**
     * Create generator (backward compatibility)
     */
    @Transactional
    public CodeGenerator create(RequestContext context, CodeGeneratorRequest request) {
        return createBaseGenerator(context, request);
    }
    
    /**
     * Update generator (backward compatibility)
     */
    @Transactional
    public CodeGenerator update(RequestContext context, Long id, CodeGeneratorRequest request) {
        return updateGenerator(context, id, request);
    }
    
    /**
     * Get generator by ID
     */
    @Transactional(readOnly = true)
    public CodeGenerator getById(RequestContext context, Long id) {
        return generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException("Generator not found: " + id));
    }
    
    /**
     * Delete generator (backward compatibility)
     */
    @Transactional
    public void delete(RequestContext context, Long id) {
        deleteGenerator(context, id);
    }
    
    /**
     * Search generators
     */
    @Transactional(readOnly = true)
    public Page<CodeGenerator> search(RequestContext context, String entity, String type, Pageable pageable) {
        if (entity != null && !entity.trim().isEmpty() && !entity.equals("#")) {
            return searchGenerators(context.getCompanyId(), entity, pageable);
        }
        return getAllGenerators(context.getCompanyId(), pageable);
    }

    /**
     * Create BASE generator (template)
     */
    @Transactional
    public CodeGenerator createBaseGenerator(RequestContext context, CodeGeneratorRequest request) {
        // Validate pattern
        if (!patternProcessor.validatePattern(request.getPattern())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_invalid_code_pattern);
        }
        
        // Check if BASE generator already exists
        if (generatorRepo.existsBaseGenerator(context.getCompanyId(), request.getEntity())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_already_exists);
        }
        
        // Create BASE generator
        CodeGenerator generator = CodeGenerator.createBase(
            context, request.getEntity(), request.getPattern(), request.getPolicy());
        
        // Set additional properties
        generator.setResetPolicy(request.getReset());
        generator.setMinSeqLength(request.getMinSeqLength());
        generator.setMaxSeq(request.getMaxSeq());
        generator.setInitSeq(request.getInitSeq());
        
        // Validate and save
        generator.validate();
        CodeGenerator saved = generatorRepo.save(generator);
        
        // Cache the generator
        cacheService.putToCache(saved.getCacheKey(), saved);
        
        log.info("Created BASE generator: {} for entity: {}", saved.getId(), request.getEntity());
        return saved;
    }
    
    /**
     * Create DYNAMIC generator from BASE template
     */
    @Transactional
    public CodeGenerator createDynamicGenerator(RequestContext context, String entity, String dynamicKey) {
        // Get or create BASE generator first (auto-initialization)
        CodeGenerator baseGenerator = getOrCreateBaseGenerator(context, entity);
        
        // Check if DYNAMIC generator already exists
        if (generatorRepo.existsDynamicGenerator(context.getCompanyId(), entity, dynamicKey)) {
            return generatorRepo.findDynamicGenerator(context.getCompanyId(), entity, dynamicKey)
                    .orElseThrow(() -> new BusinessException("Dynamic generator exists but not found"));
        }
        
        // Create DYNAMIC generator from BASE
        CodeGenerator dynamicGenerator = CodeGenerator.createDynamic(baseGenerator, dynamicKey);
        dynamicGenerator.setCreateBy(context.getRequester());
        dynamicGenerator.setUpdateBy(context.getRequester());
        
        // Validate and save
        dynamicGenerator.validate();
        CodeGenerator saved = generatorRepo.save(dynamicGenerator);
        
        // Cache the generator
        cacheService.putToCache(saved.getCacheKey(), saved);
        
        log.info("Created DYNAMIC generator: {} for entity: {} with key: {}", 
                saved.getId(), entity, dynamicKey);
        return saved;
    }
    
    /**
     * Update generator
     */
    @Transactional
    public CodeGenerator updateGenerator(RequestContext context, Long id, CodeGeneratorRequest request) {
        CodeGenerator generator = generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException("Generator not found: " + id));
        
        // Validate pattern if changed
        if (request.getPattern() != null && !request.getPattern().equals(generator.getPattern())) {
            if (!patternProcessor.validatePattern(request.getPattern())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_invalid_code_pattern);
        }
        }
        
        // Update properties
        generator.updateFromRequest(context, request);
        generator.validate();
        
        CodeGenerator updated = generatorRepo.save(generator);
        
        // Update cache
        cacheService.putToCache(updated.getCacheKey(), updated);
        
        log.info("Updated generator: {} for entity: {}", id, generator.getEntity());
        return updated;
    }
    
    /**
     * Delete generator (soft delete)
     */
    @Transactional
    public void deleteGenerator(RequestContext context, Long id) {
        CodeGenerator generator = generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException("Generator not found: " + id));
        
        generator.setStatus(ApplicationConstants.ENTITY_INACTIVE);
        generator.setUpdateBy(context.getRequester());
        generator.setModifiedDate(context.getRequestTime());
        
        generatorRepo.save(generator);
        
        // Remove from cache
        cacheService.removeFromCache(generator.getCacheKey());
        
        log.info("Deleted generator: {} for entity: {}", id, generator.getEntity());
    }
    
    // =============== Query Operations ===============
    
    /**
     * Get BASE generator for entity
     */
    @Transactional(readOnly = true)
    public Optional<CodeGenerator> getBaseGenerator(Long companyId, String entity) {
        return generatorRepo.findBaseGenerator(companyId, entity);
    }
    
    /**
     * Get or create BASE generator for entity (auto-initialization)
     */
    @Transactional
    public CodeGenerator getOrCreateBaseGenerator(RequestContext context, String entity) {
        // Try to get existing base generator
        Optional<CodeGenerator> existing = getBaseGenerator(context.getCompanyId(), entity);
        if (existing.isPresent()) {
            return existing.get();
        }
        
        // Auto-create base generator with default pattern
        String defaultPattern = DEFAULT_PATTERNS.getOrDefault(entity, "{YYYY}{MM}{DD}_{SEQ}");
        
        log.info("Auto-creating base generator for entity: {} with pattern: {}", entity, defaultPattern);
        
        CodeGeneratorRequest request = CodeGeneratorRequest.builder()
                .entity(entity)
                .pattern(defaultPattern)
                .policy(ApplicationConstants.SequencePolicy.per_object.name())
                .reset(ApplicationConstants.SequenceReset.daily.name())
                .initSeq(1L)
                .maxSeq(9999L)
                .minSeqLength(3)
                .build();
        
        return createBaseGenerator(context, request);
    }
    

    /**
     * Get or create DYNAMIC generator
     */
    @Transactional
    public CodeGenerator getOrCreateDynamicGenerator(RequestContext context, String entity, String dynamicKey) {
        // Try cache first
        String cacheKey = String.format("code_generator:%d:%s:DYNAMIC:%s", 
                                      context.getCompanyId(), entity, dynamicKey);
        
        CodeGenerator cached = cacheService.getFromCache(cacheKey);
        if (cached != null) {
            // Convert from cache format (simplified since we now use new model)
            return generatorRepo.findDynamicGenerator(context.getCompanyId(), entity, dynamicKey)
                    .orElse(null);
        }
        
        // Try database
        Optional<CodeGenerator> existing = generatorRepo.findDynamicGenerator(
            context.getCompanyId(), entity, dynamicKey);
        
        if (existing.isPresent()) {
            // Cache and return
            cacheService.putToCache(cacheKey, existing.get());
            return existing.get();
        }

        // Create new DYNAMIC generator
        return createDynamicGenerator(context, entity, dynamicKey);
    }
    
    /**
     * Get all generators for entity
     */
    @Transactional(readOnly = true)
    public List<CodeGenerator> getAllGenerators(Long companyId, String entity) {
        return generatorRepo.findAllByEntity(companyId, entity);
    }
    
    /**
     * Get all generators for company with pagination
     */
    @Transactional(readOnly = true)
    public Page<CodeGenerator> getAllGenerators(Long companyId, Pageable pageable) {
        return generatorRepo.findAllByCompany(companyId, pageable);
    }
    
    /**
     * Search generators by entity pattern
     */
    @Transactional(readOnly = true)
    public Page<CodeGenerator> searchGenerators(Long companyId, String entityPattern, Pageable pageable) {
        return generatorRepo.searchByEntity(companyId, "%" + entityPattern + "%", pageable);
    }
    
    // =============== Code Generation Operations ===============
    
    /**
     * Generate single code
     */
    public String generateCode(RequestContext context, String entity, String dynamicKey, 
                              Map<String, Object> params) {

        CodeGenerator generator =generatorRepo.findBaseGenerator(context.getCompanyId(),entity).orElseThrow(()->new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));
        if (generator.getSequencePolicy().equals(ApplicationConstants.SequencePolicy.per_object.name()) && dynamicKey != null && !dynamicKey.trim().isEmpty()) {
            // Use DYNAMIC generator (auto-creates BASE if needed)
            generator = getOrCreateDynamicGenerator(context, entity, dynamicKey);
        }
        
        // Check if sequence needs reset
        if (generator.needsReset()) {
            generator.resetSequence();
            generatorRepo.save(generator);
        }
        
        // Generate code using Redis atomic operations
        long sequence = cacheService.incrementSequence(
            generator.getCompanyId(), 
            generator.getEntity(), 
            generator.getDynamicKey() != null ? generator.getDynamicKey() : "BASE"
        );
        
        // Handle max sequence reset
        if (generator.getMaxSeq() != null && sequence > generator.getMaxSeq()) {
            long initSeq = generator.getInitSeq() != null ? generator.getInitSeq() : 1L;
            cacheService.setSequence(
                generator.getCompanyId(), 
                generator.getEntity(), 
                generator.getDynamicKey() != null ? generator.getDynamicKey() : "BASE",
                initSeq
            );
            sequence = initSeq;
            generator.resetSequence();
            generatorRepo.save(generator);
        }
        
        // Convert params to String map
        Map<String, String> stringParams = convertParams(params);
        
        // Generate code using pattern processor
        String code = patternProcessor.processPattern(generator.getPattern(), sequence, stringParams, generator.getMinSeqLength());
        
        log.debug("Generated code: {} using generator: {} with sequence: {}", 
                 code, generator.getDisplayName(), sequence);
        
        return code;
    }

    /**
     * Generate multiple codes (batch)
     */
    public List<String> generateCodes(RequestContext context, CodeGenerator generator, String dynamicKey,
                                     int count, Map<String, Object> params) {

        if (generator.getSequencePolicy().equals(ApplicationConstants.SequencePolicy.per_object.name()) && dynamicKey != null && !dynamicKey.trim().isEmpty()) {
            // Use DYNAMIC generator (auto-creates BASE if needed)
            generator = getOrCreateDynamicGenerator(context, generator.getGeneratorType(), dynamicKey);
        }
        
        // Check if sequence needs reset
        if (generator.needsReset()) {
            generator.resetSequence();
            generatorRepo.save(generator);
        }
        
        // Generate batch sequences using Redis
        long startSeq = cacheService.batchIncrementSequence(
            generator.getCompanyId(),
            generator.getEntity(),
            generator.getDynamicKey() != null ? generator.getDynamicKey() : "BASE",
            count
        );
        
        // Convert params to String map
        Map<String, String> stringParams = convertParams(params);
        
        // Generate codes manually (batch processing)
        List<String> codes = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            String code = patternProcessor.processPattern(generator.getPattern(), startSeq + i, stringParams, generator.getMinSeqLength());
            codes.add(code);
        }
        return codes;
    }
    
    // =============== Maintenance Operations ===============
    
    /**
     * Reset sequences for entity
     */
    @Transactional
    public int resetSequencesForEntity(Long companyId, String entity) {
        int updated = generatorRepo.resetSequencesForEntity(companyId, entity);
        
        // Clear cache for entity (manual cleanup)
        List<CodeGenerator> generators = generatorRepo.findAllByEntity(companyId, entity);
        for (CodeGenerator gen : generators) {
            cacheService.removeFromCache(gen.getCacheKey());
        }
        
        log.info("Reset sequences for entity: {} in company: {}, affected: {}", entity, companyId, updated);
        return updated;
    }
    
    /**
     * Synchronize Redis sequences to database
     */
    @Transactional
    public void syncSequencesToDatabase(Long companyId, String entity) {
        List<CodeGenerator> generators = generatorRepo.findAllByEntity(companyId, entity);
        
        for (CodeGenerator generator : generators) {
            try {
                // Get current sequence from Redis using existing method
                String seqKey = generator.getSequenceKey();
                Long redisSeq = null;
                try {
                    // Use the atomic long from Redis directly
                    org.redisson.api.RAtomicLong atomicSeq = cacheService.getRedissonClient().getAtomicLong(seqKey);
                    if (atomicSeq.isExists()) {
                        redisSeq = atomicSeq.get();
                    }
                } catch (Exception e) {
                    log.warn("Failed to get Redis sequence for key: {}", seqKey, e);
                }
                
                if (redisSeq != null && !redisSeq.equals(generator.getCurrentSeq())) {
                    generatorRepo.updateSequence(generator.getId(), redisSeq);
                    log.debug("Synced sequence for generator: {} from {} to {}", 
                             generator.getDisplayName(), generator.getCurrentSeq(), redisSeq);
                }
            } catch (Exception e) {
                log.warn("Failed to sync sequence for generator: {}", generator.getDisplayName(), e);
            }
        }
    }
    

    
    // =============== Utility Methods ===============

    /**
     * Convert Object params to String params for PatternProcessor
     */
    private Map<String, String> convertParams(Map<String, Object> params) {
        if (params == null) return new java.util.HashMap<>();
        
        Map<String, String> stringParams = new java.util.HashMap<>();
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            if (entry.getValue() != null) {
                stringParams.put(entry.getKey(), entry.getValue().toString());
            }
        }
        return stringParams;
    }
    
    // =============== Legacy Methods (Backward Compatibility) ===============
    
    /**
     * Get or create by pattern (legacy method)
     */
    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern) {
        return getOrCreateByPattern(context, entity, pattern, ApplicationConstants.SequencePolicy.common.name());
    }
    
    /**
     * Get or create by pattern with policy (legacy method)
     */
    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern, String policy) {
        // Try to get BASE generator first
        Optional<CodeGenerator> base = getBaseGenerator(context.getCompanyId(), entity);
        if (base.isPresent()) {
            return base.get();
        }
        
        // Create new BASE generator
        CodeGeneratorRequest request = CodeGeneratorRequest.builder()
                .entity(entity)
                .pattern(pattern)
                .policy(policy)
                .maxSeq(CodeGenerator.DEFAULT_MAX_SEQ)
                .minSeqLength(4)
                .initSeq(1L)
                .build();
        
        return createBaseGenerator(context, request);
    }
    
    /**
     * Generate code with generator object (legacy method)
     */
    public String generateCode(RequestContext context, CodeGenerator generator, Map<String, String> params) {
        Map<String, Object> objectParams = new java.util.HashMap<>();
        if (params != null) {
            objectParams.putAll(params);
        }
        
        String dynamicKey = generator.isDynamicGenerator() ? generator.getDynamicKey() : null;
        return generateCode(context, generator.getEntity(), dynamicKey, objectParams);
    }
    
    /**
     * Generate multiple codes (legacy method)
     */
    public List<String> generateMultipleCodes(RequestContext context, CodeGenerator generator, 
                                            Map<String, String> params, int count) {
        Map<String, Object> objectParams = new java.util.HashMap<>();
        if (params != null) {
            objectParams.putAll(params);
        }
        
        String dynamicKey = generator.isDynamicGenerator() ? generator.getDynamicKey() : null;
        return generateCodes(context, generator, dynamicKey, count, objectParams);
    }

    /**
     * Update sequence (legacy method)
     */
    @Transactional
    public void updateSeq(CodeGenerator generator, Long sequence) {
        generatorRepo.updateSequence(generator.getId(), sequence);
    }
    
    /**
     * Reset sequence (legacy method)
     */
    @Transactional
    public void resetSequence(RequestContext context, Long id) {
        CodeGenerator generator = generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException("Generator not found: " + id));
        
        generator.resetSequence();
        generatorRepo.save(generator);
        
        // Clear cache
        cacheService.removeFromCache(generator.getCacheKey());
    }
    
    /**
     * Sync all sequences to database (legacy method)
     */
    @Transactional
    public void syncAllSequencesToDatabase() {
        // Get all entities and sync their sequences
        List<String> entities = List.of("Item", "Lot", "Header", "Transaction");
        for (String entity : entities) {
            try {
                syncSequencesToDatabase(1L, entity); // Default company for now
            } catch (Exception e) {
                log.warn("Failed to sync sequences for entity: {}", entity, e);
            }
        }
    }

    /**
     * Preview code (legacy method)
     */
    public String previewCode(String pattern, Map<String, String> params) {
        try {
            return patternProcessor.processPattern(pattern, 1L, params, 4);
        } catch (Exception e) {
            log.warn("Failed to preview code with pattern: {}", pattern, e);
            return "PREVIEW-ERROR";
        }
    }
    
    // =============== Helper Methods ===============
    
    private String createDynamicKeyFromParams(Map<String, String> params) {
        if (params == null || params.isEmpty()) return null;
        
        StringBuilder key = new StringBuilder();
        params.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    if (key.length() > 0) key.append("-");
                    key.append(entry.getValue());
                });
        
        return key.toString();
    }
    
    private String extractDynamicKeyFromParams(Map<String, Object> params) {
        if (params == null) return null;
        
        // Try to extract dynamic key from common parameter names
        Object typeObj = params.get("type");
        Object groupObj = params.get("group");
        
        if (typeObj != null && groupObj != null) {
            return typeObj.toString() + "-" + groupObj.toString();
        } else if (typeObj != null) {
            return typeObj.toString();
        }
        
        return null;
    }


}
