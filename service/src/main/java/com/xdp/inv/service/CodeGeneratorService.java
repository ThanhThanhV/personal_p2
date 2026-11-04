/*
package com.xdp.inv.service;

import com.xdp.inv.cache.CodeGeneratorCacheService;
import com.xdp.inv.dto.ItemWithCategoryInfo;
import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.model.CodeGenerator;
import com.xdp.inv.repository.CodeGeneratorRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.utils.PatternUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

*/
/**
 * Fixed CodeGeneratorService with clear field semantics
 * No more confusion between code, type, pattern fields
 *//*

@Service
@RequiredArgsConstructor
@Slf4j
public class CodeGeneratorService {

    @Value("${nspace.generator.defaut:{\"Lot\":{\"pattern\":\"LOT-{ITEM}-{YYYY}{MM}{DD}-{SEQ}\",\"reset\":\"none\",\"policy\":\"per-object\"},\"Header\":{\"pattern\":\"{transCode}-{YYYY}{MM}{DD}-{SEQ}\",\"reset\":\"daily\",\"policy\":\"per-object\"},\"Item\":{\"pattern\":\"{TYPE}-{GROUP}-{SEQ}\",\"reset\":\"none\",\"policy\":\"per-object\"},\"Transaction\":{\"pattern\":\"{HEADER}-{SEQ}\",\"reset\":\"none\",\"policy\":\"per-object\"}}}")
    private String defaultPattern;

    private final CodeGeneratorRepo generatorRepo;
    private final CodeGeneratorCacheService cacheService;
    private final PatternUtils patternProcessor;

    protected JsonObject patterns;

    @PostConstruct
    public void init() {
        patterns = new JsonObject(defaultPattern);
    }


    // =============== CRUD Operations ===============

    */
/**
     * Create generator (backward compatibility)
     *//*

    @Transactional
    public CodeGenerator create(RequestContext context, CodeGeneratorRequest request) {
        return createBaseGenerator(context, request);
    }

    */
/**
     * Update generator (backward compatibility)
     *//*

    @Transactional
    public CodeGenerator update(RequestContext context, Long id, CodeGeneratorRequest request) {
        return updateGenerator(context, id, request);
    }

    */
/**
     * Get generator by ID
     *//*

    @Transactional(readOnly = true)
    public CodeGenerator getById(RequestContext context, Long id) {
        return generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));
    }

    */
/**
     * Delete generator (backward compatibility)
     *//*

    @Transactional
    public void delete(RequestContext context, Long id) {
        deleteGenerator(context, id);
    }

    */
/**
     * Search generators
     *//*

    @Transactional(readOnly = true)
    public Page<CodeGenerator> search(RequestContext context, String entity, String type, Pageable pageable) {
        if (entity != null && !entity.trim().isEmpty() && !entity.equals("#")) {
            return searchGenerators(context.getCompanyId(), entity, pageable);
        }
        return getAllGenerators(context.getCompanyId(), pageable);
    }

    */
/**
     * Create BASE generator (template)
     *//*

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
        generator.setReset(request.getReset());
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

    */
/**
     * Create DYNAMIC generator from BASE template
     *//*

    @Transactional
    public CodeGenerator createDynamicGenerator(RequestContext context, String entity, String code) {
        // Get or create BASE generator first (auto-initialization)
        CodeGenerator baseGenerator = getOrCreateBaseGenerator(context, entity);

        // Check if DYNAMIC generator already exists
        if (generatorRepo.existsDynamicGenerator(context.getCompanyId(), entity, code)) {
            return generatorRepo.findDynamicGenerator(context.getCompanyId(), entity, code)
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));
        }

        // Create DYNAMIC generator from BASE
        CodeGenerator dynamicGenerator = CodeGenerator.createDynamic(baseGenerator, code);
        dynamicGenerator.setCreateBy(context.getRequester());
        dynamicGenerator.setUpdateBy(context.getRequester());

        // Validate and save
        dynamicGenerator.validate();
        CodeGenerator saved = generatorRepo.save(dynamicGenerator);

        // Cache the generator
        cacheService.putToCache(saved.getCacheKey(), saved);

        log.info("Created DYNAMIC generator: {} for entity: {} with key: {}",
                saved.getId(), entity, code);
        return saved;
    }

    */
/**
     * Update generator
     *//*

    @Transactional
    public CodeGenerator updateGenerator(RequestContext context, Long id, CodeGeneratorRequest request) {
        CodeGenerator generator = generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));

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

    */
/**
     * Delete generator (soft delete)
     *//*

    @Transactional
    public void deleteGenerator(RequestContext context, Long id) {
        CodeGenerator generator = generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));

        generator.setStatus(ApplicationConstants.ENTITY_INACTIVE);
        generator.setUpdateBy(context.getRequester());
        generator.setModifiedDate(context.getRequestTime());

        generatorRepo.save(generator);

        // Remove from cache
        cacheService.removeFromCache(generator.getCacheKey());

        log.info("Deleted generator: {} for entity: {}", id, generator.getEntity());
    }

    // =============== Query Operations ===============

    */
/**
     * Get BASE generator for entity
     *//*

    @Transactional(readOnly = true)
    public Optional<CodeGenerator> getBaseGenerator(Long companyId, String entity) {
        return generatorRepo.findBaseGenerator(companyId, entity);
    }

    */
/**
     * Get or create BASE generator for entity (auto-initialization)
     *//*

    @Transactional
    public CodeGenerator getOrCreateBaseGenerator(RequestContext context, String entity) {
        // Try to get existing base generator
        Optional<CodeGenerator> existing = getBaseGenerator(context.getCompanyId(), entity);
        if (existing.isPresent()) {
            return existing.get();
        }

        // Auto-create base generator with default pattern
        JsonObject config = patterns.getJsonObject(entity);
        String defaultPattern = config.getString("pattern", "{YYYY}{MM}{DD}_{SEQ}");
        String policy = config.getString("policy", ApplicationConstants.SequencePolicy.per_object.name());
        String reset = config.getString("reset", ApplicationConstants.SequenceReset.daily.name());
        log.info("Auto-creating base generator for entity: {} with pattern: {}", entity, defaultPattern);
        CodeGeneratorRequest request = CodeGeneratorRequest.builder()
                .entity(entity)
                .pattern(defaultPattern)
                .policy(policy)
                .reset(reset)
                .initSeq(1L)
                .maxSeq(9999L)
                .minSeqLength(4)
                .build();
        return createBaseGenerator(context, request);
    }


    */
/**
     * Get or create DYNAMIC generator
     *//*

    @Transactional
    public CodeGenerator getOrCreateDynamicGenerator(RequestContext context, String entity, String code) {
        // Try cache first
        String cacheKey = String.format("code_generator:%d:%s:DYNAMIC:%s",
                context.getCompanyId(), entity, code);

        CodeGenerator cached = cacheService.getFromCache(cacheKey);
        if (cached != null) {
            // Convert from cache format (simplified since we now use new model)
            return generatorRepo.findDynamicGenerator(context.getCompanyId(), entity, code)
                    .orElse(null);
        }

        // Try database
        Optional<CodeGenerator> existing = generatorRepo.findDynamicGenerator(
                context.getCompanyId(), entity, code);

        if (existing.isPresent()) {
            // Cache and return
            cacheService.putToCache(cacheKey, existing.get());
            return existing.get();
        }

        // Create new DYNAMIC generator
        return createDynamicGenerator(context, entity, code);
    }

    */
/**
     * Get all generators for entity
     *//*

    @Transactional(readOnly = true)
    public List<CodeGenerator> getAllGenerators(Long companyId, String entity) {
        return generatorRepo.findAllByEntity(companyId, entity);
    }

    */
/**
     * Get all generators for company with pagination
     *//*

    @Transactional(readOnly = true)
    public Page<CodeGenerator> getAllGenerators(Long companyId, Pageable pageable) {
        return generatorRepo.findAllByCompany(companyId, pageable);
    }

    */
/**
     * Search generators by entity pattern
     *//*

    @Transactional(readOnly = true)
    public Page<CodeGenerator> searchGenerators(Long companyId, String entityPattern, Pageable pageable) {
        return generatorRepo.searchByEntity(companyId, "%" + entityPattern + "%", pageable);
    }

    // =============== Code Generation Operations ===============

    */
/**
     * Generate single code
     *//*

    public String generateCode(RequestContext context, String entity, String code,
                               Map<String, Object> params) {

        CodeGenerator generator = getOrCreateBaseGenerator(context, entity);
        if (generator.getPolicy().equals(ApplicationConstants.SequencePolicy.per_object.name()) && code != null && !code.trim().isEmpty()) {
            // Use DYNAMIC generator (auto-creates BASE if needed)
            generator = getOrCreateDynamicGenerator(context, entity, code);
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
                generator.getCode() != null ? generator.getCode() : "BASE"
        );

        // Handle max sequence reset
        if (generator.getMaxSeq() != null && sequence > generator.getMaxSeq()) {
            long initSeq = generator.getInitSeq() != null ? generator.getInitSeq() : 1L;
            cacheService.setSequence(
                    generator.getCompanyId(),
                    generator.getEntity(),
                    generator.getCode() != null ? generator.getCode() : "BASE",
                    initSeq
            );
            sequence = initSeq;
            generator.resetSequence();
            generatorRepo.save(generator);
        }
        // Generate code using pattern processor
        String generatedCode = patternProcessor.processPattern(generator.getPattern(), sequence, params, generator.getMinSeqLength());
        log.debug("Generated code: {} using generator: {} with sequence: {}", generatedCode, generator.getDisplayName(), sequence);

        return generatedCode;
    }

    */
/**
     * Generate multiple codes (batch)
     *//*

    public List<String> generateCodes(RequestContext context, CodeGenerator generator, String code,
                                      List<ItemWithCategoryInfo<?>> items, Map<String, Object> params) {

        if (generator.getPolicy().equals(ApplicationConstants.SequencePolicy.per_object.name()) && code != null && !code.trim().isEmpty()) {
            generator = getOrCreateDynamicGenerator(context, generator.getEntity(), code);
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
                generator.getCode() != null ? generator.getCode() : "BASE", items.size());
        // Generate codes manually (batch processing)
        List<String> codes = new java.util.ArrayList<>();
        AtomicLong seq = new AtomicLong(startSeq);
        for (ItemWithCategoryInfo<?> item : items) {
            String generatedCode = patternProcessor.processPattern(generator.getPattern(), seq.getAndIncrement(), item.getCategoryInfo().createPatternParams(), generator.getMinSeqLength());
            item.setCode(generatedCode);
            codes.add(generatedCode);
        }
        return codes;
    }

    public List<String> generateCodes(RequestContext context, String entity, String code,
                                      int count, Map<String, Object> params) {
        CodeGenerator generator = getOrCreateBaseGenerator(context, entity);
        if (generator.getPolicy().equals(ApplicationConstants.SequencePolicy.per_object.name()) && code != null && !code.trim().isEmpty()) {
            // Use DYNAMIC generator (auto-creates BASE if needed)
            generator = getOrCreateDynamicGenerator(context, entity, code);
        }
        return generateCodes(context, generator, code, count, params);
    }

    */
/**
     * Generate multiple codes (batch)
     *//*

    public List<String> generateCodes(RequestContext context, CodeGenerator generator, String code,
                                      int count, Map<String, Object> params) {

        if (generator.getPolicy().equals(ApplicationConstants.SequencePolicy.per_object.name()) && code != null && !code.trim().isEmpty()) {
            // Use DYNAMIC generator (auto-creates BASE if needed)
            generator = getOrCreateDynamicGenerator(context, generator.getType(), code);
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
                generator.getCode() != null ? generator.getCode() : "BASE",
                count
        );
        // Generate codes manually (batch processing)
        List<String> codes = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            String generatedCode = patternProcessor.processPattern(generator.getPattern(), startSeq + i, params, generator.getMinSeqLength());
            codes.add(generatedCode);
        }
        return codes;
    }

    // =============== Maintenance Operations ===============

    */
/**
     * Reset sequences for entity
     *//*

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

    */
/**
     * Synchronize Redis sequences to database
     *//*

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

                if (redisSeq != null && !redisSeq.equals(generator.getSeq())) {
                    generatorRepo.updateSequence(generator.getId(), redisSeq);
                    log.debug("Synced sequence for generator: {} from {} to {}",
                            generator.getDisplayName(), generator.getSeq(), redisSeq);
                }
            } catch (Exception e) {
                log.warn("Failed to sync sequence for generator: {}", generator.getDisplayName(), e);
            }
        }
    }

    */
/**
     * Get or create by pattern (legacy method)
     *//*

    @Transactional
    public CodeGenerator getOrCreateByPattern(RequestContext context, String entity, String pattern) {
        return getOrCreateByPattern(context, entity, pattern, ApplicationConstants.SequencePolicy.common.name());
    }

    */
/**
     * Get or create by pattern with policy (legacy method)
     *//*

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

    */
/**
     * Generate code with generator object (legacy method)
     *//*

    public String generateCode(RequestContext context, CodeGenerator generator, Map<String, String> params) {
        Map<String, Object> objectParams = new java.util.HashMap<>();
        if (params != null) {
            objectParams.putAll(params);
        }

        String code = generator.isDynamicGenerator() ? generator.getCode() : null;
        return generateCode(context, generator.getEntity(), code, objectParams);
    }

    */
/**
     * Generate multiple codes (legacy method)
     *//*

    public List<String> generateMultipleCodes(RequestContext context, CodeGenerator generator,
                                              Map<String, String> params, int count) {
        Map<String, Object> objectParams = new HashMap<>();
        if (params != null) {
            objectParams.putAll(params);
        }

        String code = generator.isDynamicGenerator() ? generator.getCode() : null;
        return generateCodes(context, generator, code, count, objectParams);
    }


    */
/**
     * Reset sequence (legacy method)
     *//*

    @Transactional
    public void resetSequence(RequestContext context, Long id) {
        CodeGenerator generator = generatorRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));

        generator.resetSequence();
        generatorRepo.save(generator);

        // Clear cache
        cacheService.removeFromCache(generator.getCacheKey());
    }

    */
/**
     * Sync all sequences to database (legacy method)
     *//*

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

}
*/
