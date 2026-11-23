package com.album.last.order.controller;

import com.album.last.common.ApiResponse;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {

    private static final int MAX_PAGE_SIZE = 100;

    private final EntityManager entityManager;

    /**
     * 管理员查询订单。
     *
     * 所有筛选条件都可以单独使用，也可以组合使用。
     *
     * page 从 0 开始。
     */
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<PageResult<AdminOrderItem>> searchOrders(
            @RequestParam(name = "orderNo", required = false)
            String orderNo,

            @RequestParam(name = "username", required = false)
            String username,

            @RequestParam(name = "status", required = false)
            OrderStatus status,

            @RequestParam(name = "merchantId", required = false)
            Long merchantId,

            @RequestParam(name = "activityId", required = false)
            Long activityId,

            @RequestParam(name = "page", defaultValue = "0")
            int page,

            @RequestParam(name = "size", defaultValue = "20")
            int size
    ) {
        return queryOrders(
                orderNo,
                username,
                status,
                merchantId,
                activityId,
                page,
                size
        );
    }

    /**
     * 保留原有方法签名，供已有测试和调用方使用。
     */
    @Transactional(readOnly = true)
    public ApiResponse<PageResult<AdminOrderItem>> listOrders(
            String orderNo,
            String username,
            OrderStatus status,
            int page,
            int size
    ) {
        return queryOrders(
                orderNo,
                username,
                status,
                null,
                null,
                page,
                size
        );
    }

    private ApiResponse<PageResult<AdminOrderItem>> queryOrders(
            String orderNo,
            String username,
            OrderStatus status,
            Long merchantId,
            Long activityId,
            int page,
            int size
    ) {
        validatePage(page, size);
        validateId("商家编号", merchantId);
        validateId("活动编号", activityId);

        String normalizedOrderNo = normalize(orderNo);
        String normalizedUsername = normalize(username);

        StringBuilder fromAndWhere = new StringBuilder("""
                from OrderEntity o
                left join UserEntity u on u.id = o.userId
                left join MerchantEntity m on m.id = o.merchantId
                where 1 = 1
                """);

        if (normalizedOrderNo != null) {
            fromAndWhere.append(" and o.orderNo = :orderNo");
        }

        if (normalizedUsername != null) {
            fromAndWhere.append(" and u.username = :username");
        }

        if (status != null) {
            fromAndWhere.append(" and o.status = :status");
        }

        if (merchantId != null) {
            fromAndWhere.append(" and o.merchantId = :merchantId");
        }

        if (activityId != null) {
            fromAndWhere.append(" and o.activityId = :activityId");
        }

        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(o) " + fromAndWhere,
                Long.class
        );

        setParameters(
                countQuery,
                normalizedOrderNo,
                normalizedUsername,
                status,
                merchantId,
                activityId
        );

        long total = countQuery.getSingleResult();

        TypedQuery<Object[]> dataQuery = entityManager.createQuery(
                """
                select o, u.username, m.merchantName
                """
                        + fromAndWhere
                        + " order by o.createdAt desc, o.id desc",
                Object[].class
        );

        setParameters(
                dataQuery,
                normalizedOrderNo,
                normalizedUsername,
                status,
                merchantId,
                activityId
        );

        List<Object[]> rows = dataQuery
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();

        List<AdminOrderItem> items = new ArrayList<>();

        for (Object[] row : rows) {
            OrderEntity order = (OrderEntity) row[0];
            String orderUsername = (String) row[1];
            String merchantName = (String) row[2];

            items.add(new AdminOrderItem(
                    order.getId(),
                    order.getOrderNo(),
                    order.getActivityId(),
                    order.getAlbumId(),
                    order.getUserId(),
                    orderUsername,
                    order.getMerchantId(),
                    merchantName,
                    order.getUnitPrice(),
                    order.getQuantity(),
                    order.getTotalAmount(),
                    order.getStatus(),
                    order.getSource(),
                    order.getCreatedAt(),
                    order.getPaymentDeadline(),
                    order.getPaidAt(),
                    order.getClosedAt(),
                    order.getCloseReason(),
                    order.getRefundedAt(),
                    order.getRefundReason()
            ));
        }

        return ApiResponse.success(
                new PageResult<>(items, page, size, total)
        );
    }

    private void setParameters(
            TypedQuery<?> query,
            String orderNo,
            String username,
            OrderStatus status,
            Long merchantId,
            Long activityId
    ) {
        if (orderNo != null) {
            query.setParameter("orderNo", orderNo);
        }

        if (username != null) {
            query.setParameter("username", username);
        }

        if (status != null) {
            query.setParameter("status", status);
        }

        if (merchantId != null) {
            query.setParameter("merchantId", merchantId);
        }

        if (activityId != null) {
            query.setParameter("activityId", activityId);
        }
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }

    private void validateId(String name, Long id) {
        if (id != null && id <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    name + "必须大于 0"
            );
        }
    }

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

    public record AdminOrderItem(
            Long id,
            String orderNo,
            Long activityId,
            Long albumId,
            Long userId,
            String username,
            Long merchantId,
            String merchantName,
            BigDecimal unitPrice,
            Integer quantity,
            BigDecimal totalAmount,
            OrderStatus status,
            OrderSource source,
            LocalDateTime createdAt,
            LocalDateTime paymentDeadline,
            LocalDateTime paidAt,
            LocalDateTime closedAt,
            String closeReason,
            LocalDateTime refundedAt,
            String refundReason
    ) {
    }
}