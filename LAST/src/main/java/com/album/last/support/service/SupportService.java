package com.album.last.support.service;

import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.notification.realtime.NotificationCreated;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.support.SupportConversation;
import com.album.last.support.SupportConversationRepository;
import com.album.last.support.SupportMessage;
import com.album.last.support.SupportMessageRepository;
import com.album.last.user.UserRole;
import lombok.AllArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@AllArgsConstructor
public class SupportService {

    private static final int MAX_PAGE_SIZE = 100;

    private final OrderRepository orderRepository;

    private final MerchantRepository merchantRepository;

    private final SupportConversationRepository conversationRepository;

    private final SupportMessageRepository messageRepository;

    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Map<Long, Long> getUnreadCountsByOrder(LoginUser loginUser, List<Long> orderIds) {
        requireRole(loginUser, UserRole.FAN);
        if (orderIds.isEmpty()) return Map.of();

        Map<Long, Long> counts = new HashMap<>();
        for (var row : messageRepository.countUnreadByOrderIds(
                loginUser.getId(), orderIds.stream().distinct().toList())) {
            counts.put(row.getOrderId(), row.getUnreadCount());
        }
        return counts;
    }

    /**
     * 粉丝针对自己的订单创建客服会话。
     *
     * 已有会话时直接返回已有会话。
     */
    @Transactional
    public ConversationResponse createConversation(
            LoginUser loginUser,
            Long orderId
    ) {
        requireRole(loginUser, UserRole.FAN);

        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "订单不存在"
                ));

        if (!order.getUserId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只能咨询自己的订单"
            );
        }

        SupportConversation conversation = conversationRepository
                .findByOrderId(orderId)
                .orElseGet(() -> {
                    SupportConversation newConversation =
                            new SupportConversation();

                    newConversation.setOrderId(order.getId());
                    newConversation.setFanId(order.getUserId());

                    return conversationRepository.save(newConversation);
                });

        return toConversationResponse(
                conversation,
                UserRole.FAN
        );
    }

    /**
     * 粉丝查询自己的客服会话。
     */
    @Transactional(readOnly = true)
    public PageResponse<ConversationResponse> getMyConversations(
            LoginUser loginUser,
            int page,
            int size
    ) {
        requireRole(loginUser, UserRole.FAN);

        Page<SupportConversation> result = conversationRepository
                .findByFanIdOrderByIdDesc(
                        loginUser.getId(),
                        createPageRequest(page, size)
                );

        return toPageResponse(
                result.map(conversation ->
                        toConversationResponse(
                                conversation,
                                UserRole.FAN
                        )
                )
        );
    }

    /**
     * 商家查询自己订单的客服会话。
     */
    @Transactional(readOnly = true)
    public PageResponse<ConversationResponse> getMerchantConversations(
            LoginUser loginUser,
            int page,
            int size
    ) {
        requireRole(loginUser, UserRole.MERCHANT);

        MerchantEntity merchant = findCurrentMerchant(loginUser);

        Page<SupportConversation> result = conversationRepository
                .findMerchantConversations(
                        merchant.getId(),
                        createPageRequest(page, size)
                );

        return toPageResponse(
                result.map(conversation ->
                        toConversationResponse(
                                conversation,
                                UserRole.MERCHANT
                        )
                )
        );
    }

    /**
     * 粉丝或订单所属商家发送消息。
     */
    @Transactional
    public MessageResponse sendMessage(
            LoginUser loginUser,
            Long conversationId,
            String content
    ) {
        SupportConversation conversation =
                findAccessibleConversation(
                        loginUser,
                        conversationId
                );

        if (content == null || content.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息内容不能为空"
            );
        }

        String trimmedContent = content.trim();

        if (trimmedContent.length() > 1000) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息内容不能超过 1000 个字符"
            );
        }

        SupportMessage message = new SupportMessage();
        message.setConversationId(conversation.getId());
        message.setSenderId(loginUser.getId());
        message.setSenderRole(loginUser.getRole().name());
        message.setContent(trimmedContent);

        /*
         * 新消息对接收方来说是未读。
         */
        message.setRead(false);

        SupportMessage savedMessage = messageRepository.save(message);

        // 事务提交后通知对应粉丝刷新未读数，不为粉丝自己发送的消息推送。
        if (loginUser.getRole() == UserRole.MERCHANT) {
            eventPublisher.publishEvent(new NotificationCreated(conversation.getFanId()));
        }

        return toMessageResponse(savedMessage);
    }

    /**
     * 查看指定会话的聊天消息。
     *
     * 查询消息不会自动标记已读，
     * 前端展示消息后应调用标记已读接口。
     */
    @Transactional(readOnly = true)
    public PageResponse<MessageResponse> getMessages(
            LoginUser loginUser,
            Long conversationId,
            int page,
            int size
    ) {
        SupportConversation conversation =
                findAccessibleConversation(
                        loginUser,
                        conversationId
                );

        Page<SupportMessage> result = messageRepository
                .findByConversationIdOrderByIdAsc(
                        conversation.getId(),
                        createPageRequest(page, size)
                );

        return toPageResponse(
                result.map(this::toMessageResponse)
        );
    }

    /**
     * 查询当前登录用户收到的未读客服消息总数。
     */
    @Transactional(readOnly = true)
    public UnreadCountResponse getUnreadCount(LoginUser loginUser) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        if (loginUser.getRole() == UserRole.FAN) {
            long unreadCount = messageRepository.countUnreadForFan(
                    loginUser.getId()
            );

            return new UnreadCountResponse(unreadCount);
        }

        if (loginUser.getRole() == UserRole.MERCHANT) {
            MerchantEntity merchant = findCurrentMerchant(loginUser);

            long unreadCount =
                    messageRepository.countUnreadForMerchant(
                            merchant.getId()
                    );

            return new UnreadCountResponse(unreadCount);
        }

        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "无权查看客服消息"
        );
    }

    /** 粉丝查看商家发送的消息，按时间倒序分页。 */
    @Transactional(readOnly = true)
    public PageResponse<MerchantMessageResponse> getMerchantMessages(
            LoginUser loginUser, boolean unreadOnly, int page, int size) {
        requireRole(loginUser, UserRole.FAN);
        var result = messageRepository.findMerchantMessagesForFan(
                loginUser.getId(), unreadOnly, createPageRequest(page, size));
        return toPageResponse(result.map(row -> {
            SupportMessage message = (SupportMessage) row[0];
            return new MerchantMessageResponse(message.getId(), message.getConversationId(),
                    (Long) row[1], message.getContent(), message.getCreatedAt(), message.isRead());
        }));
    }

    public record MerchantMessageResponse(Long id, Long conversationId, Long orderId,
                                          String content, LocalDateTime createdAt, boolean read) { }

    /**
     * 标记当前会话中，指定消息及之前的消息为已读。
     *
     * 只处理对方发来的消息，不处理自己发送的消息。
     */
    @Transactional
    public MarkReadResponse markMessagesAsRead(
            LoginUser loginUser,
            Long conversationId,
            Long lastMessageId
    ) {
        SupportConversation conversation =
                findAccessibleConversation(
                        loginUser,
                        conversationId
                );

        if (lastMessageId == null || lastMessageId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息 ID 必须大于 0"
            );
        }

        /*
         * 校验这个消息确实属于当前会话，
         * 避免传入其他会话的消息 ID。
         */
        SupportMessage lastMessage = messageRepository
                .findById(lastMessageId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "消息不存在"
                ));

        if (!conversation.getId().equals(
                lastMessage.getConversationId()
        )) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息不属于当前会话"
            );
        }

        String otherRole = getOtherSenderRole(loginUser.getRole());

        int updatedCount = messageRepository.markAsRead(
                conversation.getId(),
                otherRole,
                lastMessageId
        );

        return new MarkReadResponse(updatedCount);
    }

    /**
     * 检查当前用户是否有权访问会话。
     */
    private SupportConversation findAccessibleConversation(
            LoginUser loginUser,
            Long conversationId
    ) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        SupportConversation conversation = conversationRepository
                .findById(conversationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "客服会话不存在"
                ));

        if (loginUser.getRole() == UserRole.FAN) {
            if (conversation.getFanId().equals(loginUser.getId())) {
                return conversation;
            }

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权访问该客服会话"
            );
        }

        if (loginUser.getRole() == UserRole.MERCHANT) {
            MerchantEntity merchant = findCurrentMerchant(loginUser);

            OrderEntity order = orderRepository
                    .findById(conversation.getOrderId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "会话对应的订单不存在"
                    ));

            if (merchant.getId().equals(order.getMerchantId())) {
                return conversation;
            }

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权访问该客服会话"
            );
        }

        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "无权访问该客服会话"
        );
    }

    /**
     * 当前粉丝接收商家消息；
     * 当前商家接收粉丝消息。
     */
    private String getOtherSenderRole(UserRole role) {
        if (role == UserRole.FAN) {
            return UserRole.MERCHANT.name();
        }

        if (role == UserRole.MERCHANT) {
            return UserRole.FAN.name();
        }

        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "无权查看客服消息"
        );
    }

    /**
     * 根据登录用户 ID 查询商家资料。
     */
    private MerchantEntity findCurrentMerchant(LoginUser loginUser) {
        return merchantRepository.findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "当前账号没有对应的商家资料"
                ));
    }

    /**
     * 检查登录用户身份。
     */
    private void requireRole(
            LoginUser loginUser,
            UserRole requiredRole
    ) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        if (loginUser.getRole() != requiredRole) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权访问此功能"
            );
        }
    }

    /**
     * 创建分页条件。
     */
    private PageRequest createPageRequest(int page, int size) {
        if (page < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "页码不能小于 0"
            );
        }

        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "每页数量必须在 1 到 100 之间"
            );
        }

        return PageRequest.of(page, size);
    }

    /**
     * 会话实体转响应对象，并附上当前用户的未读数量。
     */
    private ConversationResponse toConversationResponse(
            SupportConversation conversation,
            UserRole currentRole
    ) {
        String otherRole = getOtherSenderRole(currentRole);

        long unreadCount = messageRepository
                .countByConversationIdAndSenderRoleAndReadFalse(
                        conversation.getId(),
                        otherRole
                );

        return new ConversationResponse(
                conversation.getId(),
                conversation.getOrderId(),
                conversation.getFanId(),
                conversation.getCreatedAt(),
                unreadCount
        );
    }

    /**
     * 消息实体转响应对象。
     */
    private MessageResponse toMessageResponse(
            SupportMessage message
    ) {
        return new MessageResponse(
                message.getId(),
                message.getConversationId(),
                message.getSenderId(),
                message.getSenderRole(),
                message.getContent(),
                message.getCreatedAt(),
                message.isRead()
        );
    }

    /**
     * 分页结果转响应对象。
     */
    private <T> PageResponse<T> toPageResponse(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }

    /**
     * 客服会话响应。
     */
    public record ConversationResponse(
            Long id,
            Long orderId,
            Long fanId,
            LocalDateTime createdAt,
            long unreadCount
    ) {
    }

    /**
     * 客服消息响应。
     */
    public record MessageResponse(
            Long id,
            Long conversationId,
            Long senderId,
            String senderRole,
            String content,
            LocalDateTime createdAt,
            boolean read
    ) {
    }

    /**
     * 未读总数响应。
     */
    public record UnreadCountResponse(
            long unreadCount
    ) {
    }

    /**
     * 标记已读响应。
     */
    public record MarkReadResponse(
            int updatedCount
    ) {
    }

    /**
     * 分页响应。
     */
    public record PageResponse<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }
}
