//package com.xdp.inv.service;
//
//import com.fasterxml.jackson.databind.ObjectMapper;
//import com.xdp.inv.dto.ScanEventDTO;
//import com.xdp.inv.model.ScanEvent;
//import com.xdp.inv.repository.ScanEventRepo;
//import com.xdp.lib.dto.RequestContext;
//import com.xdp.lib.exceptions.BusinessException;
//import com.xdp.lib.utils.MapperUtils;
//import com.xdp.scm_inv.sdk.dto.ItemDTO;
//import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
//import lombok.AccessLevel;
//import lombok.experimental.FieldDefaults;
//import lombok.extern.slf4j.Slf4j;
//import org.apache.commons.lang3.ObjectUtils;
//import org.redisson.api.RBucket;
//import org.redisson.api.RKeys;
//import org.redisson.api.RedissonClient;
//import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.messaging.simp.SimpMessagingTemplate;
//import org.springframework.scheduling.annotation.Scheduled;
//import org.springframework.stereotype.Service;
//import org.springframework.transaction.annotation.Transactional;
//
//import java.time.LocalDateTime;
//import java.time.ZoneId;
//import java.time.temporal.ChronoUnit;
//import java.util.*;
//import java.util.concurrent.TimeUnit;
//import java.util.stream.Collectors;
//import java.util.stream.Stream;
//
//@Slf4j
//@Service
//@FieldDefaults(level = AccessLevel.PRIVATE)
//public class ScanEventService {
//
//    final ObjectMapper mapper = new ObjectMapper();
//
//    static final String REDIS_KEY_PREFIX = "scm-inv-service:scan-event:";
//    static final int REDIS_TTL_MINUTES = 30;
//
//    @Autowired
//    public ScanEventRepo repo;
//
//    @Autowired
//    public ItemService itemService;
//
//    @Autowired
//    public RedissonClient redissonClient;
//
//    @Autowired
//    public SimpMessagingTemplate messagingTemplate;
//
//    @Transactional
//    public ScanEventDTO create(RequestContext context, ScanEventDTO dto) {
//        if (ObjectUtils.isEmpty(dto)) {
//            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
//        }
//        ApplicationConstants.ScanEventType.fromValue(dto.getEventType());
//
//        ScanEvent entity = ScanEvent.create(context, dto);
//
//        // Luu vao Redis voi TTL
//        String redisKey = buildRedisKey(context, entity.getId());
//        RBucket<ScanEvent> bucket = redissonClient.getBucket(redisKey);
//        bucket.set(entity, REDIS_TTL_MINUTES, TimeUnit.MINUTES);
//
//        log.info("Scan event created in Redis: {} for header: {}", entity.getId(), entity.getHeaderId());
//
//        dto = MapperUtils.copy(entity, new ScanEventDTO());
//
//        if (Objects.equals(ApplicationConstants.ScanEventType.ADD_ROW_ITEM.getValue(), dto.getEventType())) {
//            ItemDTO itemDTO = itemService.getByCode(context, dto.getCode());
//            if (ObjectUtils.isNotEmpty(itemDTO)) {
//                Object data = mapper.convertValue(itemDTO, Map.class);
//                dto.setData(data);
//            }
//        }
//
//        // Broadcast real-time toi browser qua WebSocket
//        broadcastNewScanEvent(context, dto);
//
//        return dto;
//    }
//
//    /**
//     * Lay danh sach events dang pending
//     * Strategy: Redis first, fallback to DB
//     */
//    @Transactional(readOnly = true)
//    public List<ScanEvent> getNewEvents(RequestContext context, Long headerId) {
//        // Tim trong Redis truoc
//        List<ScanEvent> eventsFromRedis = getEventsFromRedis(context, headerId);
//
//        if (!eventsFromRedis.isEmpty()) {
//            log.info("---> Found {} events in Redis for headerId: {}", eventsFromRedis.size(), headerId);
//            return eventsFromRedis;
//        }
//
//        // Neu Redis empty, tim trong DB
//        log.info("---> Redis empty, querying DB for headerId: {}", headerId);
//        List<ScanEvent> eventsFromDb = getEventsFromDatabase(context, headerId);
//
//        // Sync lai vao Redis
//        if (ObjectUtils.isNotEmpty(eventsFromDb)) {
//            syncEventsToRedis(context, eventsFromDb);
//            log.info("Synced {} events from DB to Redis for headerId: {}", eventsFromDb.size(), headerId);
//        }
//
//        return eventsFromDb;
//    }
//
//    private List<ScanEvent> getEventsFromRedis(RequestContext context, Long headerId) {
//        String pattern = buildRedisKeyPattern(context);
//
//        try {
//            RKeys keys = redissonClient.getKeys();
//            Iterable<String> matchingKeys = keys.getKeysByPattern(pattern);
//
//            List<ScanEvent> events = new ArrayList<>();
//            for (String key : matchingKeys) {
//                RBucket<ScanEvent> bucket = redissonClient.getBucket(key);
//                ScanEvent event = bucket.get();
//
//                if (event != null && event.getHeaderId().equals(headerId)) {
//                    events.add(event);
//                }
//            }
//
//            return events;
//        } catch (Exception e) {
//            log.error("Error reading from Redis, will fallback to DB", e);
//            return Collections.emptyList();
//        }
//    }
//
//    @Transactional(readOnly = true)
//    public List<ScanEvent> getEventsFromDatabase(RequestContext context, Long headerId) {
//        try (
//                Stream<ScanEvent> stream = repo.getAllByCompanyIdAndHeaderIdAndState(
//                        context.getCompanyId(),
//                        headerId,
//                        ApplicationConstants.STATE.NEW.name()
//                )
//        ) {
//            return stream.collect(Collectors.toList());
//        } catch (Exception e) {
//            log.error("---> Error querying database for headerId: {}", headerId, e);
//            return Collections.emptyList();
//        }
//    }
//
//    /**
//     * Sync events từ DB vào Redis
//     */
//    private void syncEventsToRedis(RequestContext context, List<ScanEvent> events) {
//        events.forEach(event -> {
//            try {
//                String redisKey = buildRedisKey(context, event.getId());
//                RBucket<ScanEvent> bucket = redissonClient.getBucket(redisKey);
//
//                // Tinh toan TTL con lai dua vao createDate Tính toán TTL còn lại dựa vào createDate
//                long remainingMinutes = calculateRemainingTTL(event.getCreateDate());
//
//                if (remainingMinutes > 0) {
//                    bucket.set(event, remainingMinutes, TimeUnit.MINUTES);
//                    log.info("---> Synced event {} to Redis with TTL {} minutes", event.getId(), remainingMinutes);
//                } else {
//                    log.warn("---> Event {} is expired, skipping Redis sync", event.getId());
//                }
//            } catch (Exception e) {
//                log.error("---> Error syncing event {} to Redis", event.getId(), e);
//            }
//        });
//    }
//
//    /**
//     * Tinh toan TTL con lai
//     */
//    private long calculateRemainingTTL(Instant createDate) {
//        if (createDate == null) {
//            return REDIS_TTL_MINUTES;
//        }
//
//        LocalDateTime createTime = createDate.toInstant()
//                .atZone(ZoneId.systemDefault())
//                .toLocalDateTime();
//
//        LocalDateTime expiryTime = createTime.plusMinutes(REDIS_TTL_MINUTES);
//        LocalDateTime now = LocalDateTime.now();
//
//        long remainingMinutes = ChronoUnit.MINUTES.between(now, expiryTime);
//
//        return Math.max(0, remainingMinutes);
//    }
//
//    @Transactional
//    public void confirmEvent(RequestContext context, Long id) {
//        ScanEvent entity;
//
//        // Tim trong Redis truoc
//        String redisKey = buildRedisKey(context, id);
//        RBucket<ScanEvent> bucket = redissonClient.getBucket(redisKey);
//        entity = bucket.get();
//
//        // Neu khong co trong Redis, tim trong DB
//        if (ObjectUtils.isEmpty(entity)) {
//            log.warn("---> Event {} not found in Redis, checking DB", id);
//            entity = repo.findByCompanyIdAndIdAndState(
//                    context.getCompanyId(),
//                    id,
//                    ApplicationConstants.STATE.NEW.name()
//            ).orElseThrow(() -> new BusinessException("Scan event not found or already processed"));
//        }
//
//        // Danh dau PROCESSED va luu vao DB
//        entity.markProcessed(context);
//        repo.save(entity);
//
//        // Xoa khoi Redis neu co
//        bucket.delete();
//
//        log.info("Scan event confirmed and saved to DB: {}", id);
//
//        // Broadcast confirmed event
//        broadcastEventConfirmed(context, entity);
//    }
//
//    @Transactional
//    public void rejectEvent(RequestContext context, Long id) {
//        ScanEvent entity;
//
//        // Tim trong Redis truoc
//        String redisKey = buildRedisKey(context, id);
//        RBucket<ScanEvent> bucket = redissonClient.getBucket(redisKey);
//        entity = bucket.get();
//
//        // Neu khong co trong Redis, Tim trong DB
//        if (entity == null) {
//            log.warn("---> Event {} not found in Redis, checking DB", id);
//            entity = repo.findByCompanyIdAndIdAndState(
//                    context.getCompanyId(),
//                    id,
//                    ApplicationConstants.STATE.NEW.name()
//            ).orElseThrow(() -> new BusinessException("Scan event not found"));
//
//            repo.delete(entity);
//        } else {
//            bucket.delete();
//        }
//
//        log.info("Scan event rejected and removed: {}", id);
//
//        // Broadcast rejected event
//        broadcastEventRejected(context, entity);
//    }
//
//    @Transactional(readOnly = true)
//    public long countNewEvents(RequestContext context, Long headerId) {
//        return getNewEvents(context, headerId).size();
//    }
//
//    /**
//     * Force sync tat ca events tu DB vào Redis
//     * Dung khi can khoi phuc cache khi Redis restart
//     */
//    @Transactional(readOnly = true)
//    public int syncAllNewEventsToRedis(RequestContext context) {
//        try {
//            // Lay tat ca du lieu NEW tu DB
//            List<ScanEvent> allPendingEvents = repo.findAllByCompanyIdAndState(
//                    context.getCompanyId(),
//                    ApplicationConstants.STATE.NEW.name()
//            );
//
//            if (allPendingEvents.isEmpty()) {
//                log.info("No pending events found in DB to sync");
//                return 0;
//            }
//
//            // Sync vao Redis
//            syncEventsToRedis(context, allPendingEvents);
//
//            log.info("---> Synced {} pending events from DB to Redis", allPendingEvents.size());
//            return allPendingEvents.size();
//        } catch (Exception e) {
//            log.error("Error syncing all pending events to Redis", e);
//            return 0;
//        }
//    }
//
//    public void markProcessed(RequestContext context, Long id) {
//        ScanEvent entity = repo.findByCompanyIdAndId(context.getCompanyId(), id).orElse(null);
//        if (ObjectUtils.isEmpty(entity)) {
//            return;
//        }
//        entity.markProcessed(context);
//        repo.save(entity);
//    }
//
//    /**
//     * Cleanup cac events qua han
//     * Chay scheduled de don dep ca Redis & DB
//     */
//    @Scheduled(cron = "0 */10 * * * *") // Chay moi 10p
//    @Transactional
//    public void cleanupExpiredEvents() {
//        try {
//            int redisDeleted = cleanupExpiredRedisEvents();
//            int dbDeleted = cleanupExpiredDbEvents();
//
//            if (redisDeleted > 0 || dbDeleted > 0) {
//                log.info("Cleanup completed - Redis: {} events, DB: {} events",
//                        redisDeleted, dbDeleted);
//            }
//        } catch (Exception e) {
//            log.error("Error during cleanup expired events", e);
//        }
//    }
//
//    private int cleanupExpiredRedisEvents() {
//        try {
//            RKeys keys = redissonClient.getKeys();
//            Iterable<String> allKeys = keys.getKeysByPattern(REDIS_KEY_PREFIX + "*");
//
//            int deletedCount = 0;
//            for (String key : allKeys) {
//                RBucket<ScanEvent> bucket = redissonClient.getBucket(key);
//                ScanEvent event = bucket.get();
//
//                if (event == null || isEventExpired(event)) {
//                    bucket.delete();
//                    deletedCount++;
//                }
//            }
//
//            return deletedCount;
//        } catch (Exception e) {
//            log.error("---> Error cleaning up Redis events", e);
//            return 0;
//        }
//    }
//
//    private int cleanupExpiredDbEvents() {
//        try {
//            LocalDateTime expiryThresholdLdt =
//                    LocalDateTime.now().minusMinutes(REDIS_TTL_MINUTES);
//
//            Instant expiryThreshold = Instant.from(
//                    expiryThresholdLdt
//                            .atZone(ZoneId.systemDefault())
//                            .toInstant()
//            );
//
//            // Xoa cac events NEW qua TTL trong DB
//            return repo.deleteExpiredEvents(
//                    ApplicationConstants.STATE.NEW.name(),
//                    expiryThreshold
//            );
//        } catch (Exception e) {
//            log.error("---> Error cleaning up DB events", e);
//            return 0;
//        }
//    }
//
//    private void broadcastNewScanEvent(RequestContext context, ScanEventDTO dto) {
//        try {
//            String topic = String.format("/topic/scan-events/%d/%d", context.getCompanyId(), dto.getHeaderId());
//            messagingTemplate.convertAndSend(topic, dto);
//            log.info("---> Broadcasted new scan event to: {}", topic);
//        } catch (Exception e) {
//            log.error("---> Error broadcasting new scan event: {}", dto.getId(), e);
//        }
//    }
//
//    private void broadcastEventConfirmed(RequestContext context, ScanEvent event) {
//        try {
//            String topic = String.format("/topic/scan-confirmed/%d/%d", context.getCompanyId(), event.getHeaderId());
//            messagingTemplate.convertAndSend(topic, event);
//            log.info("---> Broadcasted confirmed event to: {}", topic);
//        } catch (Exception e) {
//            log.error("---> Error broadcasting confirmed event: {}", event.getId(), e);
//        }
//    }
//
//    private void broadcastEventRejected(RequestContext context, ScanEvent event) {
//        try {
//            String topic = String.format("/topic/scan-rejected/%d/%d", context.getCompanyId(), event.getHeaderId());
//            messagingTemplate.convertAndSend(topic, event);
//            log.debug("---> Broadcasted rejected event to: {}", topic);
//        } catch (Exception e) {
//            log.error("---> Error broadcasting rejected event: {}", event.getId(), e);
//        }
//    }
//
//    private String buildRedisKey(RequestContext context, Long eventId) {
//        return String.format("%s%d:%d", REDIS_KEY_PREFIX, context.getCompanyId(), eventId);
//    }
//
//    private String buildRedisKeyPattern(RequestContext context) {
//        return String.format("%s%d:*", REDIS_KEY_PREFIX, context.getCompanyId());
//    }
//
//    private boolean isEventExpired(ScanEvent event) {
//        Instant createDate = event.getCreateDate();
//        if (createDate == null) {
//            return true;
//        }
//
//        LocalDateTime createTime = createDate.toInstant()
//                .atZone(ZoneId.systemDefault())
//                .toLocalDateTime();
//
//        LocalDateTime expireTime = createTime.plusMinutes(REDIS_TTL_MINUTES);
//
//        return LocalDateTime.now().isAfter(expireTime);
//    }
//
//}