package com.album.last.config;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;
class JacksonDatesTest {
    @Test void explicitMapperRoundTripsLocalDateTime() throws Exception {
        var mapper = new JacksonConfig().objectMapper();
        var date = LocalDateTime.of(2026, 11, 21, 15, 30, 1);
        String json = mapper.writeValueAsString(date);
        assertEquals("\"2026-11-21T15:30:01\"", json);
        assertEquals(date, mapper.readValue(json, LocalDateTime.class));
    }
}
