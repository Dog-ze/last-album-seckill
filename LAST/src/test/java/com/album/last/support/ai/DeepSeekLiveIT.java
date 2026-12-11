package com.album.last.support.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class DeepSeekLiveIT {

    @Test
    void deepSeekReturnsText() {
        String model = System.getenv("DEEPSEEK_MODEL");
        if (model == null || model.isBlank()) {
            model = "deepseek-flash";
        }

        DeepSeekClient client = new DeepSeekClient(System.getenv("DEEPSEEK_API_KEY"), model, 30);
        String reply = client.chat("请只用一句中文回复：DeepSeek 接入成功。");

        assertFalse(reply.isBlank());
        System.out.println("DeepSeek 回复：" + reply);
    }
}
