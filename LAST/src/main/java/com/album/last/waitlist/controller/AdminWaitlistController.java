package com.album.last.waitlist.controller;

import com.album.last.common.ApiResponse;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/admin/waitlist")
@RequiredArgsConstructor
public class AdminWaitlistController {

    /**
     * 单次查询最多返回 100 条。
     */
    private static final int MAX_PAGE_SIZE = 100;

    private final EntityManager entityManager;

    /**
     * 管理员查询候补记录。
     *
     * 支持按商家、活动、候补状态筛选。
     *
     * 示例：
     *
     * GET /api/admin/waitlist/entries
     *
     * GET /api/admin/waitlist/entries?merchantId=1
     *
     * GET /api/admin/waitlist/entries?activityId=3&status=WAITING
     *
     * page 从 0 开始。
     */
    @GetMapping("/entries")
    @Transactional(readOnly = true)
    public ApiResponse<PageResult<AdminWaitlistEntryItem>> listEntries(
            @RequestParam(name = "merchantId", required = false)
            Long merchantId,

            @RequestParam(name = "activityId", required = false)
            Long activityId,

            @RequestParam(name = "status", required = false)
            WaitlistStatus status,

            @RequestParam(name = "page", defaultValue = "0")
            int page,

            @RequestParam(name = "size", defaultValue = "20")
            int size
    ) {
        validatePage(page, size);
        validateId("商家编号", merchantId);
        validateId("活动编号", activityId);

        String fromAndWhere = """
                from WaitlistEntryEntity w
                join ActivityEntity a on a.id = w.activityId
                left join MerchantEntity m on m.id = a.merchantId
                left join UserEntity u on u.id = w.userId
                where 1 = 1
                """;

        StringBuilder conditions = new StringBuilder(fromAndWhere);

        if (merchantId != null) {
            conditions.append(" and a.merchantId = :merchantId");
        }

        if (activityId != null) {
            conditions.append(" and w.activityId = :activityId");
        }

        if (status != null) {
            conditions.append(" and w.status = :status");
        }

        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(w) " + conditions,
                Long.class
        );

        setEntryParameters(
                countQuery,
                merchantId,
                activityId,
                status
        );

        long total = countQuery.getSingleResult();

        TypedQuery<Object[]> query = entityManager.createQuery(
                """
                select w, a.name, a.merchantId, m.merchantName, u.username
                """
                        + conditions
                        + " order by w.joinedAt asc, w.id asc",
                Object[].class
        );

        setEntryParameters(
                query,
                merchantId,
                activityId,
                status
        );

        List<Object[]> rows = query
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();

        List<AdminWaitlistEntryItem> items = new ArrayList<>();

        for (Object[] row : rows) {
            WaitlistEntryEntity entry = (WaitlistEntryEntity) row[0];

            String activityName = (String) row[1];
            Long rowMerchantId = (Long) row[2];
            String merchantName = (String) row[3];
            String username = (String) row[4];

            Long displayPosition = null;

            if (entry.getStatus() == WaitlistStatus.WAITING) {
                displayPosition = findDisplayPosition(entry);
            }

            items.add(new AdminWaitlistEntryItem(
                    entry.getId(),
                    rowMerchantId,
                    merchantName,
                    entry.getActivityId(),
                    activityName,
                    entry.getUserId(),
                    username,
                    entry.getStatus(),
                    entry.getJoinedAt(),
                    entry.getOfferedAt(),
                    entry.getOrderId(),
                    displayPosition
            ));
        }

        return ApiResponse.success(
                new PageResult<>(items, page, size, total)
        );
    }

    /**
     * 管理员查询递补及库存回补任务。
     *
     * 支持按商家、活动、任务状态筛选。
     *
     * taskStatus 可选值：
     *
     * PROCESSING：处理中
     * COMPLETED：已完成
     * FAILED：存在错误且尚未完成
     *
     * 示例：
     *
     * GET /api/admin/waitlist/records
     *
     * GET /api/admin/waitlist/records?activityId=3
     *
     * GET /api/admin/waitlist/records?taskStatus=FAILED
     */
    @GetMapping("/records")
    @Transactional(readOnly = true)
    public ApiResponse<PageResult<AdminWaitlistRecordItem>> listRecords(
            @RequestParam(name = "merchantId", required = false)
            Long merchantId,

            @RequestParam(name = "activityId", required = false)
            Long activityId,

            @RequestParam(name = "taskStatus", required = false)
            FollowupStatus taskStatus,

            @RequestParam(name = "page", defaultValue = "0")
            int page,

            @RequestParam(name = "size", defaultValue = "20")
            int size
    ) {
        validatePage(page, size);
        validateId("商家编号", merchantId);
        validateId("活动编号", activityId);

        String fromAndWhere = """
                from OrderFollowupTask t
                join ActivityEntity a on a.id = t.activityId
                left join MerchantEntity m on m.id = a.merchantId
                left join OrderEntity sourceOrder
                    on sourceOrder.id = t.sourceOrderId
                left join OrderEntity targetOrder
                    on targetOrder.id = t.targetOrderId
                left join UserEntity fromUser
                    on fromUser.id = t.fromUserId
                left join UserEntity toUser
                    on toUser.id = t.toUserId
                where 1 = 1
                """;

        StringBuilder conditions = new StringBuilder(fromAndWhere);

        if (merchantId != null) {
            conditions.append(" and a.merchantId = :merchantId");
        }

        if (activityId != null) {
            conditions.append(" and t.activityId = :activityId");
        }

        if (taskStatus != null) {
            switch (taskStatus) {
                case COMPLETED -> conditions.append(
                        " and t.completed = true"
                );

                case FAILED -> conditions.append(
                        " and t.completed = false"
                                + " and t.lastError is not null"
                                + " and trim(t.lastError) <> ''"
                );

                case PROCESSING -> conditions.append(
                        " and t.completed = false"
                                + " and (t.lastError is null"
                                + " or trim(t.lastError) = '')"
                );
            }
        }

        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(t) " + conditions,
                Long.class
        );

        setRecordParameters(
                countQuery,
                merchantId,
                activityId
        );

        long total = countQuery.getSingleResult();

        TypedQuery<Object[]> query = entityManager.createQuery(
                """
                select
                    t,
                    a.name,
                    a.merchantId,
                    m.merchantName,
                    sourceOrder,
                    targetOrder.orderNo,
                    fromUser.username,
                    toUser.username
                """
                        + conditions
                        + " order by t.createdAt desc, t.id desc",
                Object[].class
        );

        setRecordParameters(
                query,
                merchantId,
                activityId
        );

        List<Object[]> rows = query
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();

        List<AdminWaitlistRecordItem> items = new ArrayList<>();

        for (Object[] row : rows) {
            OrderFollowupTask task = (OrderFollowupTask) row[0];

            String activityName = (String) row[1];
            Long rowMerchantId = (Long) row[2];
            String merchantName = (String) row[3];
            OrderEntity sourceOrder = (OrderEntity) row[4];
            String targetOrderNo = (String) row[5];
            String fromUsername = (String) row[6];
            String toUsername = (String) row[7];

            items.add(new AdminWaitlistRecordItem(
                    task.getId(),
                    rowMerchantId,
                    merchantName,
                    task.getActivityId(),
                    activityName,
                    task.getSourceOrderId(),
                    sourceOrder == null
                            ? null
                            : sourceOrder.getOrderNo(),
                    releaseReason(sourceOrder),
                    task.getFromUserId(),
                    fromUsername,
                    task.getToUserId(),
                    toUsername,
                    task.getTargetOrderId(),
                    targetOrderNo,
                    taskStatus(task),
                    task.isRedisDone(),
                    task.isMessageDone(),
                    task.getRetryCount(),
                    task.getNextRetryAt(),
                    task.getLastError(),
                    task.getCreatedAt(),
                    task.getUpdatedAt()
            ));
        }

        return ApiResponse.success(
                new PageResult<>(items, page, size, total)
        );
    }

    /**
     * 计算当前等待用户在展示列表中的位置。
     *
     * 同一加入时间按 ID 排序，保证展示稳定。
     */
    private long findDisplayPosition(WaitlistEntryEntity entry) {
        Long count = entityManager.createQuery(
                        """
                        select count(w)
                        from WaitlistEntryEntity w
                        where w.activityId = :activityId
                          and w.status = :status
                          and (
                              w.joinedAt < :joinedAt
                              or (
                                  w.joinedAt = :joinedAt
                                  and w.id < :id
                              )
                          )
                        """,
                        Long.class
                )
                .setParameter("activityId", entry.getActivityId())
                .setParameter("status", WaitlistStatus.WAITING)
                .setParameter("joinedAt", entry.getJoinedAt())
                .setParameter("id", entry.getId())
                .getSingleResult();

        return count + 1;
    }

    private void setEntryParameters(
            TypedQuery<?> query,
            Long merchantId,
            Long activityId,
            WaitlistStatus status
    ) {
        if (merchantId != null) {
            query.setParameter("merchantId", merchantId);
        }

        if (activityId != null) {
            query.setParameter("activityId", activityId);
        }

        if (status != null) {
            query.setParameter("status", status);
        }
    }

    private void setRecordParameters(
            TypedQuery<?> query,
            Long merchantId,
            Long activityId
    ) {
        if (merchantId != null) {
            query.setParameter("merchantId", merchantId);
        }

        if (activityId != null) {
            query.setParameter("activityId", activityId);
        }
    }

    /**
     * 根据原订单状态和关闭原因判断名额释放原因。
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
     * 已完成优先级最高。
     *
     * 任务曾经失败、之后又成功时，仍显示已完成。
     */
    private FollowupStatus taskStatus(OrderFollowupTask task) {
        if (task.isCompleted()) {
            return FollowupStatus.COMPLETED;
        }

        if (task.getLastError() != null
                && !task.getLastError().isBlank()) {
            return FollowupStatus.FAILED;
        }

        return FollowupStatus.PROCESSING;
    }

    /**
     * 验证分页参数。
     *
     * page 从 0 开始。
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

    /**
     * 验证 ID 参数。
     *
     * 允许 null，表示不筛选。
     */
    private void validateId(String name, Long id) {
        if (id != null && id <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    name + "必须大于 0"
            );
        }
    }

    /**
     * 递补后续任务的展示状态。
     */
    public enum FollowupStatus {

        /**
         * 尚未完成，也没有记录错误。
         */
        PROCESSING,

        /**
         * 任务已完成。
         */
        COMPLETED,

        /**
         * 任务尚未完成，且有错误记录。
         *
         * 系统仍可能自动重试。
         */
        FAILED
    }

    /**
     * 通用分页返回。
     */
    public record PageResult<T>(
            List<T> items,
            int page,
            int size,
            long total
    ) {
    }

    /**
     * 管理端候补队列数据。
     */
    public record AdminWaitlistEntryItem(
            Long id,
            Long merchantId,
            String merchantName,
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

    /**
     * 管理端递补记录数据。
     */
    public record AdminWaitlistRecordItem(
            Long taskId,
            Long merchantId,
            String merchantName,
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
            String targetOrderNo,
            FollowupStatus taskStatus,
            boolean redisDone,
            boolean messageDone,
            int retryCount,
            LocalDateTime nextRetryAt,
            String lastError,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }
}