package com.album.last.waitlist.controller;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.user.UserRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MerchantWaitlistControllerTest {
    @Mock MerchantRepository merchants;
    @Mock ActivityRepository activities;
    @Mock EntityManager entityManager;
    @InjectMocks MerchantWaitlistController controller;

    @Test
    void merchantCannotReadAnotherMerchantsQueueOrRecords() {
        LoginUser user = new LoginUser(1L, "merchant", UserRole.MERCHANT);
        MerchantEntity merchant = new MerchantEntity();
        merchant.setId(10L);
        merchant.setStatus(MerchantStatus.ACTIVE);
        ActivityEntity activity = new ActivityEntity();
        activity.setId(3L);
        activity.setMerchantId(20L);
        when(merchants.findByUserId(1L)).thenReturn(Optional.of(merchant));
        when(activities.findById(3L)).thenReturn(Optional.of(activity));

        var queueError = assertThrows(ResponseStatusException.class,
                () -> controller.listEntries(user, 3L, null, 0, 20));
        var recordError = assertThrows(ResponseStatusException.class,
                () -> controller.listRecords(user, 3L, 0, 20));

        assertEquals(HttpStatus.FORBIDDEN, queueError.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, recordError.getStatusCode());
        verifyNoInteractions(entityManager);
    }

    @Test
    void invalidPaginationIsRejectedBeforeDatabaseAccess() {
        LoginUser user = new LoginUser(1L, "merchant", UserRole.MERCHANT);
        var error = assertThrows(ResponseStatusException.class,
                () -> controller.listEntries(user, 3L, null, -1, 20));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(merchants, activities, entityManager);
    }
}
