package com.album.last.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

@Configuration
public class UploadResourceConfig implements WebMvcConfigurer {

    private final String uploadRootLocation;

    public UploadResourceConfig(@Value("${album.upload.root-dir}") String uploadRootDir) {
        String location = Path.of(uploadRootDir).toAbsolutePath().normalize().toUri().toString();
        this.uploadRootLocation = location.endsWith("/") ? location : location + "/";
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(uploadRootLocation);
    }
}
