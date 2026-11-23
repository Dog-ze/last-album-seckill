package com.album.last.waitlist.controller;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.user.UserEntity;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/merchant/waitlist")
@RequiredArgsConstructor
public class MerchantWaitlistController {

    private static final int MAX_PAGE_SIZE = 100;

    private final MerchantRepository merchantRepository;
    private final ActivityRepository activityRepository;
    private final EntityManager entityManager;

    /**
     * 查询指定活动的候补队列。
     *
     * 示例：
     * GET /api/merchant/waitlist/entries?activityId=3&page=0&size=20
     *
     * page 从 0 开始。
     */
    @GetMapping("/entries")
    @Transactional(readOnly = true)
    public ApiResponse<PageResult<WaitlistEntryItem>> listEntries(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam Long activityId,
            @RequestParam(required = false) WaitlistStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        validatePage(page, size);

        ActivityEntity activity = requireOwnActivity(
                loginUser,
                activityId
        );

        String filter = status == null
                ? ""
                : " and w.status = :status";

        // 先查询总数，再查询分页数据，避免一次性加载所有数据。
        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(w) from WaitlistEntryEntity w "
                        + "where w.activityId = :activityId"
                        + filter,
                Long.class
        );

        countQuery.setParameter("activityId", activityId);

        if (status != null) {
            countQuery.setParameter("status", status);
        }

        long total = countQuery.getSingleResult();

        // 查询分页数据
        TypedQuery<WaitlistEntryEntity> query = entityManager.createQuery(
                "select w from WaitlistEntryEntity w "
                        + "where w.activityId = :activityId"
                        + filter
                        + " order by w.joinedAt asc, w.id asc",
                WaitlistEntryEntity.class
        );

        query.setParameter("activityId", activityId);

        if (status != null) {
            query.setParameter("status", status);
        }

        List<WaitlistEntryEntity> entries = query
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();

        Map<Long, String> usernames = loadUsernames(
                entries.stream()
                        .map(WaitlistEntryEntity::getUserId)
                        .collect(Collectors.toSet())
        );

        List<WaitlistEntryItem> items = entries.stream()
                .map(entry -> new WaitlistEntryItem(
                        entry.getId(),
                        activity.getId(),
                        activity.getName(),
                        entry.getUserId(),
                        usernames.get(entry.getUserId()),
                        entry.getStatus(),
                        entry.getJoinedAt(),
                        entry.getOfferedAt(),
                        entry.getOrderId(),
                        entry.getStatus() == WaitlistStatus.WAITING
                                ? findDisplayPosition(entry)
                                : null
                ))
                .toList();

        return ApiResponse.success(
                new PageResult<>(items, page, size, total)
        );
    }

    /**
     * 查询指定活动的递补记录和后续任务状态。
     *
     * 示例：
     * GET /api/merchant/waitlist/records?activityId=3&page=0&size=20
     */
    @GetMapping("/records")
    @Transactional(readOnly = true)
    public ApiResponse<PageResult<WaitlistRecordItem>> listRecords(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam Long activityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        validatePage(page, size);

        ActivityEntity activity = requireOwnActivity(
                loginUser,
                activityId
        );

        long total = entityManager.createQuery(
                        "select count(t) from OrderFollowupTask t "
                                + "where t.activityId = :activityId",
                        Long.class
                )
                .setParameter("activityId", activityId)
                .getSingleResult();

        List<OrderFollowupTask> tasks = entityManager.createQuery(
                        "select t from OrderFollowupTask t "
                                + "where t.activityId = :activityId "
                                + "order by t.createdAt desc, t.id desc",
                        OrderFollowupTask.class
                )
                .setParameter("activityId", activityId)
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();

        Set<Long> userIds = tasks.stream()
                .flatMap(task -> java.util.stream.Stream.of(
                        task.getFromUserId(),
                        task.getToUserId()
                ))
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, String> usernames = loadUsernames(userIds);

        Set<Long> sourceOrderIds = tasks.stream()
                .map(OrderFollowupTask::getSourceOrderId)
                .collect(Collectors.toSet());

        Map<Long, OrderEntity> sourceOrders = loadOrders(sourceOrderIds);

        List<WaitlistRecordItem> items = tasks.stream()
                .map(task -> {
                    OrderEntity sourceOrder = sourceOrders.get(
                            task.getSourceOrderId()
                    );

                    return new WaitlistRecordItem(
                            task.getId(),
                            activity.getId(),
                            activity.getName(),
                            task.getSourceOrderId(),
                            sourceOrder == null
                                    ? null
                                    : sourceOrder.getOrderNo(),
                            releaseReason(sourceOrder),
                            task.getFromUserId(),
                            usernames.get(task.getFromUserId()),
                            task.getToUserId(),
                            usernames.get(task.getToUserId()),
                            task.getTargetOrderId(),
                            taskStatus(task),
                            task.getCreatedAt(),
                            task.getUpdatedAt()
                    );
                })
                .toList();

        return ApiResponse.success(
                new PageResult<>(items, page, size, total)
        );
    }

    /**
     * 根据登录账号确定商家，再检查活动是否属于该商家。
     * 不接收前端传来的 merchantId。
     */
    private ActivityEntity requireOwnActivity(
            LoginUser loginUser,
            Long activityId
    ) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "当前账号没有商家资料"
                ));

        if (merchant.getStatus() != MerchantStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "商家当前不是正常经营状态"
            );
        }

        ActivityEntity activity = activityRepository
                .findById(activityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动不存在"
                ));

        if (!merchant.getId().equals(activity.getMerchantId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权查看其他商家的活动"
            );
        }

        return activity;
    }

    /**
     * 计算当前仍在等待的用户在展示列表中的位置。
     *
     * 相同加入时间时按记录 ID 排序，确保展示结果稳定。
     */
    private long findDisplayPosition(WaitlistEntryEntity entry) {
        Long count = entityManager.createQuery(
                        "select count(w) from WaitlistEntryEntity w "
                                + "where w.activityId = :activityId "
                                + "and w.status = :status "
                                + "and (w.joinedAt < :joinedAt "
                                + "or (w.joinedAt = :joinedAt and w.id < :id))",
                        Long.class
                )
                .setParameter("activityId", entry.getActivityId())
                .setParameter("status", WaitlistStatus.WAITING)
                .setParameter("joinedAt", entry.getJoinedAt())
                .setParameter("id", entry.getId())
                .getSingleResult();

        return count + 1;
    }

    /**
     * 加载指定用户的用户名。
     *
     * @param userIds 用户 ID 集合
     * @return 用户 ID 到用户名的映射
     */
    private Map<Long, String> loadUsernames(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }

        List<UserEntity> users = entityManager.createQuery(
                        "select u from UserEntity u where u.id in :ids",
                        UserEntity.class
                )
                .setParameter("ids", userIds)
                .getResultList();

        Map<Long, String> result = new HashMap<>();

        for (UserEntity user : users) {
            result.put(user.getId(), user.getUsername());
        }

        return result;
    }

    /**
     * 检查分页参数是否合法。
     *
     * @param page 页码，从0开始
     * @param size 每页大小
     * @throws ResponseStatusException 如果分页参数不合法
     */
    private Map<Long, OrderEntity> loadOrders(Set<Long> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }

        return entityManager.createQuery(
                        "select o from OrderEntity o where o.id in :ids",
                        OrderEntity.class
                )
                .setParameter("ids", orderIds)
                .getResultList()
                .stream()
                .collect(Collectors.toMap(
                        OrderEntity::getId,
                        order -> order
                ));
    }

    /**
     *  根据订单状态和关闭原因，生成候补释放的原因描述。
     * @param order
     * @return
     */
    private String releaseReason(OrderEntity order) {
        if (order == null) {
            return "未知";
        }

        if (order.getStatus() == OrderStatus.REFUNDED) {
            return "订单退款";
        }

        if (order.getCloseReason() != null
                && !order.getCloseReason().isBlank()) {
            return order.getCloseReason();
        }

        return "未知";
    }

    /**
     * 根据后续任务的状态，生成可读的状态描述。
     * @param task
     * @return
     */
    private String taskStatus(OrderFollowupTask task) {
        if (task.isCompleted()) {
            return "已完成";
        }

        if (task.getLastError() != null
                && !task.getLastError().isBlank()) {
            return "处理异常";
        }

        return "处理中";
    }

    /**
     * 检查分页参数是否合法。
     *
     * @param page 页码，从0开始
     * @param size 每页大小
     * @throws ResponseStatusException 如果分页参数不合法
     */
    private void validatePage(int page, int size) {
        if (page < 0
                || size < 1
                || size > MAX_PAGE_SIZE
                || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "分页参数不正确"
            );
        }
    }

    public record PageResult<T>(
            List<T> items,
            int page,
            int size,
            long total
    ) {
    }

    public record WaitlistEntryItem(
            Long id,
            Long activityId,
            String activityName,
            Long userId,
            String username,
            WaitlistStatus status,
            LocalDateTime joinedAt,
            LocalDateTime offeredAt,
            Long orderId,
            Long displayPosition
    ) {
    }

    public record WaitlistRecordItem(
            Long taskId,
            Long activityId,
            String activityName,
            Long sourceOrderId,
            String sourceOrderNo,
            String releaseReason,
            Long fromUserId,
            String fromUsername,
            Long toUserId,
            String toUsername,
            Long targetOrderId,
            String taskStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }
}