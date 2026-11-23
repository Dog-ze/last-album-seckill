package com.album.last.platformadmin;

import com.album.last.merchant.MerchantRepository;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardStatisticsServiceTest {
    @Test
    void reportsSevenDaysIncludingTodayAndZeroDays() {
        var users = mock(UserRepository.class);
        var merchants = mock(MerchantRepository.class);
        var today = LocalDate.of(2026, 11, 17);
        when(users.countByRoleAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UserRole.FAN, today.atStartOfDay(), today.plusDays(1).atStartOfDay())).thenReturn(3L);
        when(merchants.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(today.atStartOfDay(), today.plusDays(1).atStartOfDay())).thenReturn(2L);
        var result = new DashboardStatisticsService(users, merchants).lastSevenDays(today);
        assertEquals(7, result.size());
        assertEquals(today.minusDays(6), result.get(0).date());
        assertEquals(0, result.get(0).users());
        assertEquals(today, result.get(6).date());
        assertEquals(3, result.get(6).users());
        assertEquals(2, result.get(6).merchants());
    }
}
