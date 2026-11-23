package com.album.last.config;

import com.album.last.user.UserEntity;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import lombok.AllArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@AllArgsConstructor
public class InitialAdminConfig {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Bean
    public CommandLineRunner initAdminUser(@org.springframework.beans.factory.annotation.Value("${app.admin.initial-password:}") String password) {
        return args -> {
            if (password == null || password.isBlank() || userRepository.existsByUsername("admin")) {
                return;
            }

            UserEntity admin = new UserEntity();
            admin.setUsername("admin");
            admin.setPassword(passwordEncoder.encode(password));
            admin.setRole(UserRole.ADMIN);
            admin.setEnabled(true);

            userRepository.save(admin);
        };
    }
}