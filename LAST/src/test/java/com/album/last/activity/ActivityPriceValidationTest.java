package com.album.last.activity;

import com.album.last.activity.dto.ActivitySaveRequest;
import jakarta.validation.Validation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class ActivityPriceValidationTest {
    @ParameterizedTest @ValueSource(strings={"100000000", "0.015", "-1", "0"})
    void invalidPriceIsRejectedBeforePersistence(String price) {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var request=new ActivitySaveRequest(); request.setPrice(new BigDecimal(price));
            assertFalse(factory.getValidator().validateProperty(request,"price").isEmpty());
        }
    }
    @ParameterizedTest @ValueSource(strings={"0.01", "1.25", "99999999.99"})
    void validBoundaryPriceIsAccepted(String price) {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var request=new ActivitySaveRequest(); request.setPrice(new BigDecimal(price));
            assertTrue(factory.getValidator().validateProperty(request,"price").isEmpty());
        }
    }
}
