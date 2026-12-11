package com.album.last.order.seckill;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SeckillRedisKeys {
    private final boolean clusterKeys;

    public SeckillRedisKeys(@Value("${app.seckill.cluster-keys:false}") boolean clusterKeys) {
        this.clusterKeys = clusterKeys;
    }

    private String prefix(long activityId) {
        return "seckill:{" + activityId + "}:";
    }

    public String stock(long activityId) {
        return clusterKeys ? prefix(activityId) + "stock" : "seckill:activity:stock:" + activityId;
    }

    public String purchasedUsers(long activityId) {
        return clusterKeys ? prefix(activityId) + "purchased-users" : "seckill:activity:purchased-users:" + activityId;
    }

    private String marker(long activityId, String type, Object id) {
        return (clusterKeys ? prefix(activityId) : "seckill:") + type + ":" + id;
    }

    public String reservation(long activityId, String requestId) {
        return marker(activityId, "reservation", requestId);
    }

    public String rollback(long activityId, String requestId, boolean duplicate) {
        return marker(activityId, duplicate ? "duplicate-rollback" : "request-rollback", requestId);
    }

    public String followup(long activityId, long orderId) {
        return marker(activityId, "followup:done", orderId);
    }
}
