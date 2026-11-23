package com.album.last.platformadmin;

import com.album.last.merchant.MerchantRepository;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

@Service
public class DashboardStatisticsService {
    private final UserRepository users;
    private final MerchantRepository merchants;

    public DashboardStatisticsService(UserRepository users, MerchantRepository merchants) {
        this.users = users;
        this.merchants = merchants;
    }

    public List<DailyCount> lastSevenDays(LocalDate today) {
        return IntStream.rangeClosed(0, 6).mapToObj(offset -> {
            LocalDate date = today.minusDays(6 - offset);
            var start = date.atStartOfDay();
            var end = date.plusDays(1).atStartOfDay();
            return new DailyCount(date, users.countByRoleAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UserRole.FAN, start, end),
                    merchants.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(start, end));
        }).toList();
    }

    public record DailyCount(LocalDate date, long users, long merchants) { }
}
