package com.album.last.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JacksonConfig {

    @Bean
    public ObjectMapper objectMapper() {
        var dates = new com.fasterxml.jackson.databind.module.SimpleModule();
        dates.addSerializer(java.time.LocalDateTime.class, new com.fasterxml.jackson.databind.JsonSerializer<java.time.LocalDateTime>() {
            @Override public void serialize(java.time.LocalDateTime value, com.fasterxml.jackson.core.JsonGenerator generator,
                    com.fasterxml.jackson.databind.SerializerProvider provider) throws java.io.IOException {
                generator.writeString(value.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            }
        });
        dates.addDeserializer(java.time.LocalDateTime.class, new com.fasterxml.jackson.databind.JsonDeserializer<java.time.LocalDateTime>() {
            @Override public java.time.LocalDateTime deserialize(com.fasterxml.jackson.core.JsonParser parser,
                    com.fasterxml.jackson.databind.DeserializationContext context) throws java.io.IOException {
                try { return java.time.LocalDateTime.parse(parser.getText(), java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME); }
                catch (java.time.format.DateTimeParseException invalid) { throw context.weirdStringException(parser.getText(), java.time.LocalDateTime.class, "Expected ISO local date time"); }
            }
        });
        return new ObjectMapper().findAndRegisterModules().registerModule(dates);
    }
}
