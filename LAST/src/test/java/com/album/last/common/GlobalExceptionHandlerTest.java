package com.album.last.common;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerTest {
    @RestController static class Endpoint {
        @GetMapping("/sample/{id}") String get(@PathVariable Long id, @RequestParam String name) { return "ok"; }
        @GetMapping("/broken") String broken() { throw new IllegalStateException("private database details"); }
    }
    private final MockMvc mvc=MockMvcBuilders.standaloneSetup(new Endpoint())
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    @Test void malformedIdentifierAndMissingParameterAreClientErrors() throws Exception {
        mvc.perform(get("/sample/not-a-number").param("name","test")).andExpect(status().isBadRequest());
        mvc.perform(get("/sample/1")).andExpect(status().isBadRequest());
    }
    @Test void unsupportedMethodKeeps405AndAllowHeader() throws Exception {
        mvc.perform(post("/sample/1")).andExpect(status().isMethodNotAllowed()).andExpect(header().exists("Allow"));
    }
    @Test void internalExceptionDoesNotExposeDetails() throws Exception {
        mvc.perform(get("/broken")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("系统繁忙，请稍后重试"));
    }
}
