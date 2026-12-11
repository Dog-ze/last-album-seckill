package com.album.last.album.platformsupport;

import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
class PlatformSupportSendIntegrationTest {
    private static final LoginUser MERCHANT = new LoginUser(50661L, "support-merchant", UserRole.MERCHANT);
    private static final LoginUser ADMIN = new LoginUser(50661L, "support-admin", UserRole.ADMIN);

    @Autowired private PlatformSupportController controller;
    @Autowired private MerchantRepository merchants;
    @Autowired private JdbcTemplate jdbc;

    private Long merchantId;
    private Long conversationId;

    @BeforeEach
    void setUp() {
        var merchant = new MerchantEntity();
        merchant.setUserId(MERCHANT.getId());
        merchant.setMerchantName("Support retry test");
        merchant.setStatus(MerchantStatus.ACTIVE);
        merchant.setContactName("Test");
        merchant.setContactPhone("1234567890");
        merchant.setDescription("Test merchant");
        merchantId = merchants.saveAndFlush(merchant).getId();
        conversationId = controller.getOrCreateConversation(MERCHANT).getData().id();
    }

    @AfterEach
    void cleanUp() {
        if (conversationId != null) {
            jdbc.update("DELETE FROM platform_message WHERE conversation_id = ?", conversationId);
            jdbc.update("DELETE FROM platform_conversation WHERE id = ?", conversationId);
        }
        if (merchantId != null) merchants.deleteById(merchantId);
    }

    @Test
    void retryReturnsOriginalMessageAndFreshSendsCanUseTheSameText() {
        String key = messageKey();
        var first = send(MERCHANT, "请核对退款", key);
        var retry = send(MERCHANT, " 请核对退款 ", key);
        assertEquals(first, retry);
        assertEquals(1, messageCount());

        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> send(MERCHANT, "另一个问题", key)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ResponseStatusException.class, () -> send(MERCHANT, "请核对退款", "bad-id")).getStatusCode());
        assertEquals(1, messageCount());

        assertNotEquals(first.id(), send(MERCHANT, "请核对退款", messageKey()).id());
        var reply = send(ADMIN, "收到", key);
        assertNotEquals(first.id(), reply.id());
        assertEquals(reply.id(), send(ADMIN, "收到", key).id());
        assertEquals(3, messageCount());

        assertNotEquals(send(MERCHANT, "旧客户端消息", null).id(), send(MERCHANT, "旧客户端消息", null).id());
        assertEquals(5, messageCount());
    }

    @Test
    void concurrentRetriesCommitOnlyOneMessage() throws Exception {
        String key = messageKey();
        var start = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return send(MERCHANT, "并发重试", key);
            });
            var second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return send(MERCHANT, "并发重试", key);
            });
            assertEquals(first.get(10, TimeUnit.SECONDS).id(), second.get(10, TimeUnit.SECONDS).id());
            assertEquals(1, messageCount());
        } finally {
            executor.shutdownNow();
        }
    }

    private PlatformSupportController.MessageResponse send(LoginUser user, String content, String key) {
        return controller.sendMessage(user, conversationId,
                new PlatformSupportController.SendMessageRequest(content, key)).getData();
    }

    private int messageCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM platform_message WHERE conversation_id = ?",
                Integer.class, conversationId);
    }

    private static String messageKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
