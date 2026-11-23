package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.FanActivityListRepository;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import lombok.AllArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@AllArgsConstructor
public class FanActivityListService {

    /**
     * 每页最多允许查询的活动数量。
     */
    private static final int MAX_PAGE_SIZE = 50;

    /**
     * 搜索关键词最大长度。
     */
    private static final int MAX_KEYWORD_LENGTH = 100;

    private final FanActivityListRepository fanActivityListRepository;
    private final AlbumRepository albumRepository;
    private final ActivityStockService activityStockService;

    /**
     * 查询粉丝端活动列表。
     *
     * @param keyword 搜索关键词，可以为空
     * @param page 页码，从 0 开始
     * @param size 每页条数
     * @return 活动分页结果
     */
    @Transactional(readOnly = true)
    public ActivityPageResponse getActivities(
            String keyword,
            int page,
            int size
    ) {
        validatePage(page, size);

        String normalizedKeyword = normalizeKeyword(keyword);

        LocalDateTime now = LocalDateTime.now();

        Page<ActivityEntity> activityPage =
                fanActivityListRepository.searchPublishedActivities(
                        ActivityStatus.PUBLISHED,
                        now,
                        normalizedKeyword,
                        PageRequest.of(page, size)
                );

        /*
         * 一次查询本页活动关联的全部专辑，
         * 避免每一条活动都单独查询一次专辑。
         */
        List<Long> albumIds = activityPage.getContent()
                .stream()
                .map(ActivityEntity::getAlbumId)
                .distinct()
                .toList();

        Map<Long, AlbumEntity> albumMap = albumRepository
                .findAllById(albumIds)
                .stream()
                .collect(Collectors.toMap(
                        AlbumEntity::getId,
                        Function.identity()
                ));

        List<ActivityListItemResponse> items = activityPage
                .getContent()
                .stream()
                .map(activity -> {
                    AlbumEntity album = albumMap.get(
                            activity.getAlbumId()
                    );

                    if (album == null) {
                        throw new ResponseStatusException(
                                HttpStatus.SERVICE_UNAVAILABLE,
                                "活动关联的专辑不存在"
                        );
                    }

                    return toActivityListItem(
                            activity,
                            album,
                            now
                    );
                })
                .toList();

        return new ActivityPageResponse(
                items,
                activityPage.getNumber(),
                activityPage.getSize(),
                activityPage.getTotalElements(),
                activityPage.getTotalPages()
        );
    }

    /**
     * 将活动与专辑信息转换为列表需要的数据。
     */
    private ActivityListItemResponse toActivityListItem(
            ActivityEntity activity,
            AlbumEntity album,
            LocalDateTime now
    ) {
        String saleStatus;

        if (now.isBefore(activity.getSaleStartTime())) {
            /*
             * 活动尚未开始时，显示“即将开售”。
             */
            saleStatus = "NOT_STARTED";
        } else {
            /*
             * 活动开始后，从 Redis 查询当前库存。
             *
             * Redis 库存不可用时，保留原有异常，
             * 不把库存读取失败误认为已售罄。
             */
            Integer remainingStock =
                    activityStockService.getAvailableStock(
                            activity.getId()
                    );

            saleStatus = remainingStock <= 0
                    ? "SOLD_OUT"
                    : "ON_SALE";
        }

        return new ActivityListItemResponse(
                activity.getId(),
                activity.getName(),
                album.getId(),
                album.getName(),
                album.getArtistName(),
                album.getCoverUrl(),
                activity.getPrice(),
                activity.getSaleStartTime(),
                activity.getSaleEndTime(),
                saleStatus
        );
    }

    /**
     * 检查分页参数。
     */
    private void validatePage(int page, int size) {
        if (page < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "页码不能小于 0"
            );
        }

        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "每页数量必须在 1 到 50 之间"
            );
        }
    }

    /**
     * 整理搜索关键词。
     */
    private String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return "";
        }

        String normalizedKeyword = keyword.trim();

        if (normalizedKeyword.length() > MAX_KEYWORD_LENGTH) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "搜索关键词不能超过 100 个字符"
            );
        }

        return normalizedKeyword;
    }

    /**
     * 单条活动列表数据。
     */
    public record ActivityListItemResponse(
            Long activityId,
            String activityName,
            Long albumId,
            String albumName,
            String artistName,
            String coverUrl,
            BigDecimal price,
            LocalDateTime saleStartTime,
            LocalDateTime saleEndTime,
            String saleStatus
    ) {
    }

    /**
     * 活动分页数据。
     */
    public record ActivityPageResponse(
            List<ActivityListItemResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }
}