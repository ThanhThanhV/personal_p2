package com.xdp.inv.notification;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

@Component
public class WebHandler extends AbstractNoticeHandler {
    @Override
    public String getChannel() {
        return ApplicationConstants.WEB;
    }
//
    @Override
    public void sendNotification(Long companyId, String event) throws Exception {
//        super.sendNotification(companyId, event);
    }


}
