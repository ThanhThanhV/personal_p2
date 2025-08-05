package com.xdp.inv.notification;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
public class NoticeFactory {

    @Autowired
    private List<NoticeHandler> noticeHandlers;

    private final Map<String, NoticeHandler> noticeChannel = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        log.info("Task handler factory init");
        noticeHandlers.forEach(item -> {
            log.info("Notice handler: {}", item.getChannel());
            noticeChannel.put(item.getChannel(), item);
        });
    }
//
//    /**
//     * @param  channels web, email
//     */
//    public void sendNotification(Long companyId, Set<?> requests, String event, Set<String> channels) throws Exception {
//        if (requests == null || requests.isEmpty()) {
//            throw new BusinessException(InventoryConstants.ValidationCode.task_not_found);
//        }
//        if (event == null) {
//            throw new BusinessException(InventoryConstants.ValidationCode.event_not_found);
//        }
//        if (channels != null && !channels.isEmpty()) {
//            channels.forEach(chanel -> {
//                if (noticeChannel.containsKey(chanel)) {
//                    try {
//                        NoticeHandler handler = noticeChannel.get(chanel);
//                        if (handler == null) {
//                            throw new BusinessException(InventoryConstants.ValidationCode.event_not_found);
//                        }
//                        handler.sendNotification(companyId, requests, event);
//                    } catch (Exception ex) {
//                        log.error("send notice for chanel {} error", chanel, ex);
//                    }
//                }
//            });
//        }
//    }


}
