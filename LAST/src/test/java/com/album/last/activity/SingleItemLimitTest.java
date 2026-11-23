package com.album.last.activity;

import com.album.last.activity.dto.ActivitySaveRequest;
import com.album.last.activity.vo.ActivityResponse;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SingleItemLimitTest {
    @Test void activityConfigurationOnlyAcceptsSingleItemLimit() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var request = new ActivitySaveRequest();
            request.setPurchaseLimit(3);
            assertFalse(validator.validateProperty(request, "purchaseLimit").isEmpty());
            request.setPurchaseLimit(1);
            assertTrue(validator.validateProperty(request, "purchaseLimit").isEmpty());
        }
    }

    @Test void historicalLimitIsDisplayedAsOne() {
        var activity = new ActivityEntity();
        activity.setPurchaseLimit(3);
        assertEquals(1, ActivityResponse.from(activity).getPurchaseLimit());
    }
}
