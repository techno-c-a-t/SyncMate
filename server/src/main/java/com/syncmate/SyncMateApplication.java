package com.syncmate;

import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootApplication
@EnableScheduling
public class SyncMateApplication {

    public static void main(String[] args) {
        SpringApplication.run(SyncMateApplication.class, args);
    }

    // Идемпотентное предзаполнение тестовых пользователей (пароль: password123)
    @Bean
    public CommandLineRunner initTestData(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        return args -> {
            if (!userRepository.existsByUsername("alex_runner")) {
                User alex = new User("alex_runner", passwordEncoder.encode("password123"));
                alex.setDisplayName("Алексей Бегун");
                alex.setBio("Люблю утренние пробежки по набережной");
                alex.setAvatarColor("#22C55E");
                alex.setFavoriteActivity("Бег");
                userRepository.save(alex);
            }
            if (!userRepository.existsByUsername("john_doe")) {
                User john = new User("john_doe", passwordEncoder.encode("password123"));
                john.setDisplayName("Джон Доу");
                john.setBio("Готовлюсь к полумарафону");
                john.setAvatarColor("#38BDF8");
                john.setFavoriteActivity("Бег");
                userRepository.save(john);
            }
        };
    }
}
