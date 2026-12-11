package com.album.last.order.seckill;

import io.lettuce.core.cluster.SlotHash;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SeckillRedisKeysTest {
    @Test
    void legacyModeKeepsAllPersistedNames() {
        var keys = new SeckillRedisKeys(false);
        assertEquals(List.of("seckill:activity:stock:123", "seckill:activity:purchased-users:123",
                "seckill:reservation:r", "seckill:request-rollback:r",
                "seckill:duplicate-rollback:r", "seckill:followup:done:45"), all(keys));
    }

    @Test
    void scriptsShareTheActivitySlotInClusterMode() {
        var keys = new SeckillRedisKeys(true);
        var names = all(keys);
        assertEquals(6L, names.stream().distinct().count());
        for (String key : names) {
            assertEquals(SlotHash.getSlot("{123}"), SlotHash.getSlot(key));
        }
    }

    private List<String> all(SeckillRedisKeys keys) {
        return List.of(keys.stock(123L), keys.purchasedUsers(123L), keys.reservation(123L, "r"),
                keys.rollback(123L, "r", false), keys.rollback(123L, "r", true),
                keys.followup(123L, 45L));
    }
}
