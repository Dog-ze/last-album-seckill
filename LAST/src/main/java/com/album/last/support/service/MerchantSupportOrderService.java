package com.album.last.support.service;

import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.support.SupportConversation;
import com.album.last.support.SupportConversationRepository;
import com.album.last.user.UserRole;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@AllArgsConstructor
public class MerchantSupportOrderService {

    private final MerchantRepository merchantRepository;

    private final SupportConversationRepository conversationRepository;

    private final OrderRepository orderRepository;

    private final AlbumRepository albumRepository;

    /**
     * 商家查看客服会话对应的订单信息。
     *
     * 只能查看当前商家所属的订单。
     */
    @Transactional(readOnly = true)
    public SupportOrderResponse getConversationOrder(
            LoginUser loginUser,
            Long conversationId
    ) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        if (loginUser.getRole() != UserRole.MERCHANT) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只有商家可以查看订单信息"
            );
        }

        /*
         * 登录账号 ID 与商家资料 ID 不是同一个字段，
         * 需要先根据账号 ID 查询商家资料。
         */
        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "当前账号没有对应的商家资料"
                ));

        SupportConversation conversation = conversationRepository
                .findById(conversationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "客服会话不存在"
                ));

        OrderEntity order = orderRepository
                .findById(conversation.getOrderId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "会话对应的订单不存在"
                ));

        /*
         * 不能只判断用户是不是商家，还要判断订单归属。
         */
        if (!merchant.getId().equals(order.getMerchantId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权查看该订单"
            );
        }

        AlbumEntity album = albumRepository
                .findById(order.getAlbumId())
                .orElse(null);

        return new SupportOrderResponse(
                order.getId(),
                order.getOrderNo(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getQuantity(),
                order.getCreatedAt(),
                order.getPaidAt(),
                album == null ? "专辑信息不存在" : album.getName(),
                album == null ? "—" : album.getArtistName()
        );
    }

    /**
     * 客服页面展示的订单信息。
     */
    public record SupportOrderResponse(
            Long orderId,
            String orderNo,
            OrderStatus status,
            BigDecimal totalAmount,
            Integer quantity,
            LocalDateTime createdAt,
            LocalDateTime paidAt,
            String albumName,
            String artistName
    ) {
    }
}