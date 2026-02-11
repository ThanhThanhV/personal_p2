package com.xdp.inv.config;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Getter
@Setter
// Khong dung @Component ---> Khi da co @EnableConfigurationProperties(ScmProperties.class) ở @SpringBootApplication
@ConfigurationProperties(prefix = "nspace")
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ScmProperties {

    Calculate calculate;

    // WebSocket websocket;

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class Calculate {
        List<ItemCost> itemCost;

        /**
         * Map nhanh CID -> UseType
         */
        public Map<Long, ApplicationConstants.UseType> getItemCostMap() {
            if (itemCost == null) return Collections.emptyMap();
            return itemCost.stream()
                    .collect(Collectors.toMap(ItemCost::getCid, ItemCost::getUse));
        }

        /**
         * Kiem tra xem CID co phai la companyId khong ?
         */
        public boolean isCompany(Long cid) {
            ApplicationConstants.UseType useType = getItemCostMap().getOrDefault(cid, ApplicationConstants.UseType.COMPANY); // fallback default
            // Default la Company
            if (ObjectUtils.isEmpty(useType)) {
                return true;
            }
            return useType == ApplicationConstants.UseType.COMPANY;
        }

        /**
         * Kiem tra string input "company"/"site"
         */
        public static boolean isCompany(String input) {
            if (input == null) return false;
            return "COMPANY".equalsIgnoreCase(input);
        }

    }

    /*@Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class WebSocket {
        String endpoint = "/ws-inv";
        List<String> allowedOrigins = List.of("*");
        Heartbeat heartbeat = new Heartbeat();
    }*/

    /*@Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class Heartbeat {
        long server = 10000;
        long client = 10000;
    }*/

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class ItemCost {
        Long cid;
        ApplicationConstants.UseType use;
    }

}