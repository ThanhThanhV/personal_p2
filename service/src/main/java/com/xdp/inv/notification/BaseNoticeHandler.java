package com.xdp.inv.notification;

import com.xdp.config.share.ConfigApi;
import com.xdp.inv.model.Involve;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.user.share.UserService;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Component
@Slf4j
public class BaseNoticeHandler {

    @Getter
    @Value("${nspace.notice:notice}")
    public String noticeTopic;



    protected Set<Involve> getInvolveByTaskId(Set<String> roles) {
//        if (roles == null || roles.isEmpty()) {
//            return taskInvolveRepository.findByTaskId(task.getId());
//        } else {
//            return taskInvolveRepository.findByTaskIdAndRoleIn(task.getId(), roles).orElse(new HashSet<>());
//        }
        return Set.of();
    }

    public Map<String, Map<String, Object>> getLocaleUsers(Long cid, String uid, Set<String> userIds) {
        Map<String, Map<String, Object>> result = new HashMap<>();
        try {
            result = getUserService().getLocaleUsers(cid, uid, userIds);
        } catch (Exception ex) {
            log.error(ex.getMessage(), ex);
        }
        return result;
    }


    protected UserService getUserService() {
        return StaticContextAccessor.getBean(UserService.class);
    }

    protected ConfigApi getConfigApi() {
        return StaticContextAccessor.getBean(ConfigApi.class);
    }


}
