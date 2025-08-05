package com.xdp.inv.notification;

import java.util.Set;

public interface NoticeHandler {

    String getChannel();

    void sendNotification(Long companyId, String event) throws Exception;
}
