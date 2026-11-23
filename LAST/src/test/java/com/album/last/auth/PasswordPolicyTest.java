package com.album.last.auth;

import com.album.last.auth.dto.LoginRequest;
import com.album.last.auth.dto.RegisterRequest;
import com.album.last.merchant.MerchantService;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.dto.MerchantOnboardingRequest;
import com.album.last.notification.service.NotificationService;
import com.album.last.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PasswordPolicyTest {
    @Test void byteBoundaryAcceptsAsciiChineseAndEmojiWithoutTruncation() {
        for (String password : new String[]{"a".repeat(72), "汉".repeat(24), "😀".repeat(18)}) {
            assertDoesNotThrow(() -> PasswordPolicy.validate(password));
        }
        for (String password : new String[]{"a".repeat(73), "汉".repeat(25), "😀".repeat(19)}) {
            var error = assertThrows(ResponseStatusException.class, () -> PasswordPolicy.validate(password));
            assertEquals(400, error.getStatusCode().value());
        }
    }

    @Test void registrationAndLoginRejectOversizedPasswordBeforeDatabaseOrEncoder() {
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var tokens = mock(TokenService.class);
        var service = new AuthService(users, encoder, tokens);
        var registration = new RegisterRequest();
        registration.setUsername("fan"); registration.setPassword("汉".repeat(25));
        var login = new LoginRequest();
        login.setUsername("fan"); login.setPassword("汉".repeat(25));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.register(registration)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.login(login)).getStatusCode().value());
        verifyNoInteractions(users, encoder, tokens);
    }

    @Test void merchantOnboardingUsesTheSameByteLimitBeforeCreatingAnything() {
        var merchants = mock(MerchantRepository.class);
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var notifications = mock(NotificationService.class);
        var service = new MerchantService(merchants, users, encoder, notifications);
        var request = new MerchantOnboardingRequest();
        request.setPassword("汉".repeat(25));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.apply(request)).getStatusCode().value());
        verifyNoInteractions(merchants, users, encoder, notifications);
    }
}
