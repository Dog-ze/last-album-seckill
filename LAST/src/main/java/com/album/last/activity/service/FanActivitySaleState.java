package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;

import java.time.LocalDateTime;

record FanActivitySaleState(String status, Integer remainingStock) {

    static boolean isOnSale(ActivityEntity activity, LocalDateTime now) {
        return !now.isBefore(activity.getSaleStartTime())
                && now.isBefore(activity.getSaleEndTime());
    }

    static FanActivitySaleState resolve(ActivityEntity activity, LocalDateTime now, Integer stock) {
        if (now.isBefore(activity.getSaleStartTime())) {
            return new FanActivitySaleState("NOT_STARTED", activity.getTotalStock());
        }

        Integer total = activity.getTotalStock();
        Integer validStock = stock != null && total != null && stock >= 0 && stock <= total
                ? stock
                : null;

        if (!now.isBefore(activity.getSaleEndTime())) {
            return new FanActivitySaleState("ENDED", validStock);
        }
        if (validStock == null) {
            return new FanActivitySaleState("STOCK_UNAVAILABLE", null);
        }
        return new FanActivitySaleState(validStock == 0 ? "SOLD_OUT" : "ON_SALE", validStock);
    }
}
