package com.xdp.inv.notification;

import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

@Slf4j
public abstract class AbstractNoticeHandler extends BaseNoticeHandler implements NoticeHandler {

//
//    //todo check action and user_preference config notification
//    public void sendNotification(Long companyId, Set<Task> tasks, String action, String channel) throws Exception {
//        Map<String,Map<String,Set<Task>>> taskMapping=  tasks.stream().collect(Collectors.groupingBy(Task::getApplication,Collectors.groupingBy(Task::getType,Collectors.toSet())));
//        taskMapping.forEach((application,taskMap)->{
//            taskMap.forEach((type,tasks1)->{
//                try {
//                    sendNotification(companyId, application, type, tasks1, action, channel);
//                }catch (Exception ex){
//                    log.error("send notification error", ex);
//                }
//            });
//        });
//    }
//
//    public void sendNotification(Long companyId,String application,String type, Set<Task> tasks, String action, String channel) throws Exception {
//        JsonObject config = loadConfigNotice(companyId,application,type, action);
//        if (config == null) return;
//        tasks.forEach(task->{
//            try {
//                sendNotification(config, task, channel);
//            } catch (Exception e) {
//                throw new RuntimeException(e);
//            }
//        });
//    }
//
//    public void sendNotification(JsonObject config,  String channel) throws Exception {
//        if (config == null) return;
//        Set<String> involves = loadInvolves(task, Set.of());
//        if (involves == null) return;
//        List<EventRequest<Map<String, Object>>> events = new ArrayList<>();
//        Map<String, Map<String, Object>> users = getLocaleUsers(task.getCompanyId(), "system", involves);
//        events.addAll(createTaskNotice(task.getCompanyId(), channel, task, config, users));
//        if (!events.isEmpty()) {
//            publishNotice(task.getCompanyId(), getNoticeTopic(), events);
//        }
//    }
//
//    public List<EventRequest<Map<String, Object>>> createTaskNotice(Long companyId, String chanel, Task task, JsonObject templateConfig, Map<String, Map<String, Object>> users) {
//        List<EventRequest<Map<String, Object>>> events = new ArrayList<>();
//        Map<String, Object> mapperValue = transformData(task);
//        for (String userLocale : users.keySet()) {
//            String key = userLocale + "." + chanel;
//            if (templateConfig.containsKey(key)) {
//                JsonObject template = templateConfig.getJsonObject(key);
//                if (template != null) {
//                    Set<String> toUsers = users.getOrDefault(userLocale, new ConcurrentHashMap<String, Object>()).keySet();
//                    if (users.get(userLocale) != null) {
//                        Map<String, Map<String, Object>> dataUsers = JsonObject.mapFrom(users.get(userLocale)).mapTo(ConcurrentHashMap.class);
//                        mapValue(mapperValue, dataUsers);
//                    }
//                    events.add(createNotice(companyId, chanel, template, toUsers, mapperValue));
//                }
//            }
//        }
//        return events;
//    }
//
//
//    public void mapValue(Map<String, Object> mapperValue, Map<String, Map<String, Object>> users) {
//        if (!mapperValue.isEmpty()) {
//            Set<String> userIds = new HashSet<>();
//            if (!users.isEmpty()) {
//                userIds = users.keySet();
//            }
//            for (String k : mapperValue.keySet()) {
//                if (userIds.contains(String.valueOf(mapperValue.get(k)))) {
//                    Map<String, Object> user = users.get(String.valueOf(mapperValue.get(k)));
//                    String fullName = user.get("fullName") != null ? user.get("fullName").toString() : mapperValue.get(k).toString();
//                    mapperValue.put(k, fullName);
//                }
//            }
//        }
//    }
//
//    protected JsonObject loadConfigNotice(Long companyId, String application,String type, String action) {
//        try {
//            String code = getEntity() + "." + type;
//            Map<String, Object> result = getConfigApi().getTemplate(code, companyId, action, application);
//            if (result == null) {
//                return null;
//            }
//            return JsonObject.mapFrom(result);
//        } catch (Exception ex) {
//            log.error("load config notice error", ex);
//        }
//        return null;
//    }
//
//
//    public EventRequest<Map<String, Object>> createNotice(Long cid, String channel, JsonObject template, Set<String> to, Map<String, Object> mapper) {
//        EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
//        eventRequest.setCompanyId(cid);
//        eventRequest.setEvent(channel);
//        JsonObject payload = new JsonObject();
//        String subject = MapUtils.replace(mapper, template.getString(InventoryConstants.KeyMapper.title.getKey()));
//        String content = MapUtils.replace(mapper, template.getString(InventoryConstants.KeyMapper.content.getKey()));
//        payload.put(InventoryConstants.KeyMapper.subject.getKey(), subject);
//        payload.put(InventoryConstants.KeyMapper.content.getKey(), content);
//        payload.put(InventoryConstants.KeyMapper.to.getKey(), to);
//        payload.put(InventoryConstants.KeyMapper.cid.getKey(), cid);
//        eventRequest.setPayload(payload.getMap());
//        return eventRequest;
//    }
//
//


    public void publishNotice(Long companyId, String topic, List<EventRequest<Map<String, Object>>> eventRequests) {
        eventRequests.forEach(item -> {
            StaticContextAccessor.getBean(EventPublish.class).publish(topic, companyId, item);
        });
    }
//    //result always task
//    private String getEntity() {
//        return Pattern.compile("(?=\\p{Upper})").splitAsStream(Task.class.getSimpleName()).map(String::toLowerCase).collect(Collectors.joining("_"));
//    }


}
