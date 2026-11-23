package com.album.last.merchant;

import com.album.last.auth.LoginUser;
import com.album.last.notification.service.NotificationService;
import com.album.last.user.UserEntity;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MerchantActivationServiceTest {

    @Mock
    private MerchantRepository merchantRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private MerchantService merchantService;

    @Test
    void approvedMerchantBecomesMerchantOnlyAfterActivationConfirmation() {
        MerchantEntity merchant = new MerchantEntity();
        merchant.setUserId(1L);
        merchant.setStatus(MerchantStatus.ACTIVE);

        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setRole(UserRole.MERCHANT_APPLICANT);

        LoginUser loginUser = new LoginUser(1L, "merchant01", UserRole.MERCHANT_APPLICANT);

        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(merchant));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        merchantService.activate(loginUser);

        assertEquals(UserRole.MERCHANT, user.getRole());
        verify(notificationService).confirmMerchantActivation(1L);
    }
}
